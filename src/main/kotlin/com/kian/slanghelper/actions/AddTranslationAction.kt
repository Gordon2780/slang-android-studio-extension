package com.kian.slanghelper.actions

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.PlatformDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.ui.InputValidatorEx
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.kian.slanghelper.service.SlangTranslationService
import com.kian.slanghelper.settings.SlangHelperSettings
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile

class AddTranslationAction : AnAction(), DumbAware {
    override fun update(event: AnActionEvent) {
        val editor = event.getData(CommonDataKeys.EDITOR)
        val project = event.project
        event.presentation.isEnabledAndVisible =
            project != null && editor != null && editor.selectionModel.hasSelection()
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val editor = event.getData(CommonDataKeys.EDITOR)
        if (editor == null) {
            Messages.showWarningDialog(project, "请先打开一个 Dart 文件。", "Slang Flutter Helper")
            return
        }

        val file = event.getData(PlatformDataKeys.VIRTUAL_FILE)
        if (!isDartFile(file)) {
            Messages.showWarningDialog(project, "请先打开一个 Dart 文件。", "Slang Flutter Helper")
            return
        }

        val selectionModel = editor.selectionModel
        val rawSelection = selectionModel.selectedText
        if (rawSelection.isNullOrEmpty()) {
            Messages.showWarningDialog(project, "请先选中要提取的字符串。", "Slang Flutter Helper")
            return
        }

        val selectedText = unwrapSelectedString(rawSelection)
        if (selectedText.isBlank()) {
            Messages.showWarningDialog(project, "选中的字符串为空。", "Slang Flutter Helper")
            return
        }

        val suggestedKey = createSnakeCaseKey(selectedText)
        if (suggestedKey.isBlank()) {
            Messages.showWarningDialog(project, "无法从选中文本生成有效 key，请选择包含英文单词的字符串。", "Slang Flutter Helper")
            return
        }

        val userKey = Messages.showInputDialog(
            project,
            "确认或修改 slang key",
            "添加多语言（⌥ + 4）",
            null,
            suggestedKey,
            SlangKeyValidator,
        ) ?: return

        val config = SlangHelperSettings.getInstance().snapshot()
        val service = SlangTranslationService(project)
        val target = service.resolveTranslationTarget(config)
        if (target == null) {
            Messages.showErrorDialog(project, "没有找到 slang 翻译 JSON 文件。请配置 Translation file。", "Slang Flutter Helper")
            return
        }

        val finalKey = service.upsertTranslation(target, userKey, selectedText) ?: return
        val replacement = buildAccessor(config.callPrefix, finalKey, selectedText, config.accessorCase)
        val selectionStart = selectionModel.selectionStart
        val selectionEnd = selectionModel.selectionEnd

        if (!config.runSlangAfterAdd) {
            replaceSelectionAndImport(project, editor.document, selectionStart, selectionEnd, replacement, service, config)
            return
        }

        ProgressManager.getInstance().run(object : Task.Modal(project, "Slang Flutter Helper: 正在生成翻译代码", false) {
            override fun run(indicator: ProgressIndicator) {
                val result = runSlang(project.basePath, config)
                if (!result.success) {
                    error(result.message)
                }
            }

            override fun onSuccess() {
                replaceSelectionAndImport(project, editor.document, selectionStart, selectionEnd, replacement, service, config)
            }

            override fun onThrowable(error: Throwable) {
                Messages.showErrorDialog(project, "运行 slang 生成失败: ${error.message ?: error}", "Slang Flutter Helper")
            }
        })
    }

    private fun isDartFile(file: VirtualFile?): Boolean = file?.extension == "dart"

    private fun unwrapSelectedString(value: String): String {
        val trimmed = value.trim()
        val tripleQuote = Regex("""^([rR]?)(['"]{3})([\s\S]*)\2$""").matchEntire(trimmed)
        if (tripleQuote != null) {
            return tripleQuote.groupValues[3]
        }

        val quote = Regex("""^([rR]?)(['"])([\s\S]*)\2$""").matchEntire(trimmed)
        if (quote != null) {
            return quote.groupValues[3]
        }

        return value
    }

    private fun createSnakeCaseKey(value: String): String {
        val normalized = value
            .replace(Regex("""\{([^}]+)}"""), " $1 ")
            .replace(Regex("""([a-z0-9])([A-Z])"""), "$1 $2")
            .replace(Regex("""([A-Z]+)([A-Z][a-z])"""), "$1 $2")
            .lowercase()

        val words = Regex("""[a-z0-9]+""").findAll(normalized).map { it.value }.toList()
        if (words.isEmpty()) {
            return ""
        }

        val key = words.joinToString("_").replace(Regex("""_+"""), "_").trim('_')
        return if (key.firstOrNull()?.isLetter() == true) key else "t_$key"
    }

    private fun buildAccessor(prefix: String, key: String, selectedText: String, accessorCase: String): String {
        val accessor = if (accessorCase == SlangHelperSettings.ACCESSOR_CAMEL) snakeToCamel(key) else key
        val params = extractPlaceholders(selectedText)
        if (params.isEmpty()) {
            return "$prefix.$accessor"
        }

        val args = params.joinToString(", ") { "$it: $it" }
        return "$prefix.$accessor($args)"
    }

    private fun snakeToCamel(value: String): String =
        value.replace(Regex("""_([a-z0-9])""")) { match -> match.groupValues[1].uppercase() }

    private fun extractPlaceholders(value: String): List<String> =
        Regex("""\{([A-Za-z_][A-Za-z0-9_]*)}""")
            .findAll(value)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

    private fun replaceSelectionAndImport(
        project: com.intellij.openapi.project.Project,
        document: Document,
        selectionStart: Int,
        selectionEnd: Int,
        replacement: String,
        service: SlangTranslationService,
        config: SlangHelperSettings.State,
    ) {
        WriteCommandAction.runWriteCommandAction(project, "添加多语言（⌥ + 4）", null, Runnable {
            document.replaceString(selectionStart, selectionEnd, replacement)
            if (config.autoImportGeneratedFile) {
                ensureGeneratedImport(document, service, config)
            }
        })
    }

    private fun ensureGeneratedImport(
        document: Document,
        service: SlangTranslationService,
        config: SlangHelperSettings.State,
    ): String? {
        val target = service.resolveGeneratedImportTarget(config) ?: return null
        val importUri = target.importUri
        val text = document.text
        if (text.contains("import '$importUri';") || text.contains("import \"$importUri\";")) {
            return importUri
        }

        val insertOffset = findImportInsertOffset(document)
        val insertText = buildImportInsertText(document, insertOffset, "import '$importUri';")
        document.insertString(insertOffset, insertText)
        return importUri
    }

    private fun findImportInsertOffset(document: Document): Int {
        var libraryLine = -1
        var lastImportOrExportLine = -1
        var firstPartLine = -1
        var firstCodeLine = document.lineCount

        for (lineIndex in 0 until document.lineCount) {
            val text = document.lineText(lineIndex).trim()
            if (text.isBlank() || text.startsWith("//")) {
                continue
            }

            when {
                text.startsWith("library ") -> libraryLine = lineIndex
                text.startsWith("import ") || text.startsWith("export ") -> lastImportOrExportLine = lineIndex
                text.startsWith("part ") -> firstPartLine = lineIndex
                else -> {
                    firstCodeLine = lineIndex
                    break
                }
            }
        }

        return when {
            lastImportOrExportLine >= 0 -> document.getLineEndOffset(lastImportOrExportLine)
            libraryLine >= 0 -> document.getLineEndOffset(libraryLine)
            firstPartLine >= 0 -> document.getLineStartOffset(firstPartLine)
            firstCodeLine == document.lineCount -> 0
            else -> document.getLineStartOffset(firstCodeLine)
        }
    }

    private fun buildImportInsertText(document: Document, insertOffset: Int, importLine: String): String {
        val lineNumber = document.getLineNumber(insertOffset)
        val lineText = document.lineText(lineNumber)
        return if (insertOffset == document.getLineEndOffset(lineNumber) && lineText.isNotBlank()) {
            "\n$importLine"
        } else if (lineNumber == 0) {
            "$importLine\n\n"
        } else {
            "$importLine\n"
        }
    }

    private fun Document.lineText(lineIndex: Int): String {
        val start = getLineStartOffset(lineIndex)
        val end = getLineEndOffset(lineIndex)
        return getText(TextRange(start, end))
    }

    private fun runSlang(basePath: String?, config: SlangHelperSettings.State): SlangRunResult {
        if (basePath.isNullOrBlank()) {
            return SlangRunResult(false, "项目目录不存在")
        }

        return try {
            val command = resolveSlangCommand(Path.of(basePath), config)
                ?: return SlangRunResult(false, "Slang command 配置格式无效，请检查引号是否闭合。")
            val commandLine = GeneralCommandLine(command.command)
                .withParameters(command.args)
                .withWorkDirectory(Path.of(basePath).toFile())
            val output = CapturingProcessHandler(commandLine).runProcess()
            if (output.exitCode == 0) {
                SlangRunResult(true, "")
            } else {
                SlangRunResult(false, output.stderr.trim().ifEmpty { output.stdout.trim() }.ifEmpty { command.label })
            }
        } catch (error: Exception) {
            SlangRunResult(false, error.message ?: error.toString())
        }
    }

    private fun resolveSlangCommand(root: Path, config: SlangHelperSettings.State): SlangCommand? {
        if (config.slangCommand.isNotBlank()) {
            return parseCommandLine(config.slangCommand)
        }

        if (isFlutterProject(root)) {
            val fvmFlutter = root.resolve(".fvm/flutter_sdk/bin/flutter")
            if (Files.isExecutable(fvmFlutter)) {
                return SlangCommand(fvmFlutter.toString(), listOf("pub", "run", "slang"), "fvm flutter pub run slang")
            }

            return SlangCommand("flutter", listOf("pub", "run", "slang"), "flutter pub run slang")
        }

        return SlangCommand("dart", listOf("run", "slang"), "dart run slang")
    }

    private fun parseCommandLine(value: String): SlangCommand? {
        val args = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaping = false

        for (char in value.trim()) {
            if (escaping) {
                current.append(char)
                escaping = false
                continue
            }

            if (char == '\\') {
                escaping = true
                continue
            }

            if (quote != null) {
                if (char == quote) {
                    quote = null
                } else {
                    current.append(char)
                }
                continue
            }

            if (char == '\'' || char == '"') {
                quote = char
                continue
            }

            if (char.isWhitespace()) {
                if (current.isNotEmpty()) {
                    args += current.toString()
                    current.clear()
                }
                continue
            }

            current.append(char)
        }

        if (escaping) {
            current.append('\\')
        }

        if (quote != null) {
            return null
        }

        if (current.isNotEmpty()) {
            args += current.toString()
        }

        val command = args.firstOrNull() ?: return null
        return SlangCommand(command, args.drop(1), value.trim())
    }

    private fun isFlutterProject(root: Path): Boolean {
        val pubspec = root.resolve("pubspec.yaml")
        if (!pubspec.isRegularFile()) {
            return false
        }

        val content = runCatching { Files.readString(pubspec, StandardCharsets.UTF_8) }.getOrDefault("")
        return Regex("""^\s*flutter\s*:\s*$""", RegexOption.MULTILINE).containsMatchIn(content) &&
            Regex("""^\s*sdk\s*:\s*flutter\s*$""", RegexOption.MULTILINE).containsMatchIn(content)
    }

    private data class SlangCommand(
        val command: String,
        val args: List<String>,
        val label: String,
    )

    private data class SlangRunResult(
        val success: Boolean,
        val message: String,
    )

    private object SlangKeyValidator : InputValidatorEx {
        private val keyPattern = Regex("""^[a-z][a-z0-9_]*$""")

        override fun checkInput(inputString: String?): Boolean =
            inputString != null && keyPattern.matches(inputString)

        override fun canClose(inputString: String?): Boolean = checkInput(inputString)

        override fun getErrorText(inputString: String?): String? =
            if (checkInput(inputString)) {
                null
            } else {
                "key 必须以小写字母开头，只能包含小写字母、数字和下划线。"
            }
    }
}
