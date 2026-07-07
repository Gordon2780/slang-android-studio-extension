package com.kian.slanghelper.service

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import com.kian.slanghelper.model.SlangYamlConfig
import com.kian.slanghelper.settings.SlangHelperSettings
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

data class TranslationTarget(
    val path: Path,
    val displayPath: String,
)

data class GeneratedImportTarget(
    val filePath: String,
    val importUri: String,
)

class SlangTranslationService(private val project: Project) {
    fun resolveTranslationTarget(config: SlangHelperSettings.State): TranslationTarget? {
        val root = projectRoot() ?: return null

        if (config.translationFile.isNotBlank()) {
            val configured = root.resolve(config.translationFile).normalize()
            return TranslationTarget(configured, config.translationFile)
        }

        val slangConfig = readSlangYamlConfig(root)
        val autoDetected = buildTranslationPath(slangConfig)
        val candidates = listOfNotNull(
            autoDetected,
            "assets/translations/en.json",
            "lib/i18n/strings.i18n.json",
        )

        for (candidate in candidates) {
            val path = root.resolve(candidate).normalize()
            if (path.isRegularFile()) {
                return TranslationTarget(path, candidate)
            }
        }

        return autoDetected?.let {
            TranslationTarget(root.resolve(it).normalize(), it)
        }
    }

    fun upsertTranslation(target: TranslationTarget, requestedKey: String, value: String): String? {
        val jsonObject = readJsonObject(target.path) ?: return null
        var finalKey = requestedKey
        val currentValue = jsonObject.get(finalKey)

        if (currentValue?.isJsonPrimitive == true && currentValue.asJsonPrimitive.isString) {
            if (currentValue.asString == value) {
                return finalKey
            }

            finalKey = createUniqueKey(jsonObject, requestedKey)
            val choice = Messages.showOkCancelDialog(
                project,
                "key \"$requestedKey\" 已存在，将使用 \"$finalKey\"。",
                "Slang Flutter Helper",
                "继续",
                "取消",
                null,
            )
            if (choice != Messages.OK) {
                return null
            }
        } else if (currentValue != null) {
            finalKey = createUniqueKey(jsonObject, requestedKey)
            val choice = Messages.showOkCancelDialog(
                project,
                "key \"$requestedKey\" 已存在且不是字符串，将使用 \"$finalKey\"。",
                "Slang Flutter Helper",
                "继续",
                "取消",
                null,
            )
            if (choice != Messages.OK) {
                return null
            }
        }

        jsonObject.add(finalKey, JsonPrimitive(value))
        writeJsonObject(target.path, jsonObject)
        return finalKey
    }

    fun resolveGeneratedImportTarget(config: SlangHelperSettings.State): GeneratedImportTarget? {
        val root = projectRoot() ?: return null
        val packageName = readPubspecPackageName(root) ?: return null

        if (config.generatedFile.isNotBlank()) {
            buildGeneratedImportTarget(packageName, config.generatedFile)?.let { return it }
        }

        val slangConfig = readSlangYamlConfig(root)
        val candidates = buildGeneratedPathCandidates(slangConfig)
            .plus(
                listOf(
                    "lib/generated/slang.g.dart",
                    "lib/generated/translations.g.dart",
                    "lib/i18n/strings.g.dart",
                    "lib/i18n/translations.g.dart",
                    "lib/l10n/translations.g.dart",
                ),
            )
            .distinct()

        for (candidate in candidates) {
            val target = buildGeneratedImportTarget(packageName, candidate) ?: continue
            if (root.resolve(target.filePath).normalize().isRegularFile()) {
                return target
            }
        }

        return candidates.firstNotNullOfOrNull { buildGeneratedImportTarget(packageName, it) }
    }

    private fun readSlangYamlConfig(root: Path): SlangYamlConfig {
        val slangYaml = root.resolve("slang.yaml")
        if (!slangYaml.isRegularFile()) {
            return SlangYamlConfig()
        }

        val content = runCatching { Files.readString(slangYaml, StandardCharsets.UTF_8) }.getOrDefault("")
        return SlangYamlConfig(
            baseLocale = readSimpleYamlScalar(content, "base_locale"),
            inputDirectory = readSimpleYamlScalar(content, "input_directory"),
            inputFilePattern = readSimpleYamlScalar(content, "input_file_pattern"),
            outputFile = readSimpleYamlScalar(content, "output_file"),
            outputDirectory = readSimpleYamlScalar(content, "output_directory"),
            outputFileName = readSimpleYamlScalar(content, "output_file_name"),
        )
    }

    private fun readSimpleYamlScalar(content: String, key: String): String? {
        val pattern = Regex("""^\s*${Regex.escape(key)}\s*:\s*['"]?([^'"\r\n#]+)['"]?""", RegexOption.MULTILINE)
        return pattern.find(content)?.groupValues?.get(1)?.trim()
    }

    private fun buildTranslationPath(config: SlangYamlConfig): String? {
        val baseLocale = config.baseLocale ?: return null
        val inputDirectory = config.inputDirectory ?: return null
        val pattern = config.inputFilePattern ?: ".json"
        val fileName = if (pattern.contains("\$locale")) {
            pattern.replace("\$locale", baseLocale)
        } else {
            "$baseLocale${if (pattern.startsWith(".")) pattern else ".$pattern"}"
        }

        return inputDirectory.trimEnd('/', '\\') + "/" + fileName
    }

    private fun buildGeneratedPathCandidates(config: SlangYamlConfig): List<String> {
        val candidates = mutableListOf<String>()
        config.outputFile?.let { candidates += withLibVariants(it) }

        if (!config.outputDirectory.isNullOrBlank() && !config.outputFileName.isNullOrBlank()) {
            candidates += withLibVariants("${config.outputDirectory.trimEnd('/', '\\')}/${config.outputFileName}")
        }

        return candidates
    }

    private fun withLibVariants(value: String): List<String> {
        val normalized = normalizeWorkspacePath(value) ?: return emptyList()
        return if (normalized.startsWith("lib/")) {
            listOf(normalized)
        } else {
            listOf(normalized, "lib/$normalized")
        }
    }

    private fun buildGeneratedImportTarget(packageName: String, filePath: String): GeneratedImportTarget? {
        val normalized = normalizeWorkspacePath(filePath) ?: return null
        if (!normalized.startsWith("lib/")) {
            return null
        }

        return GeneratedImportTarget(
            filePath = normalized,
            importUri = "package:$packageName/${normalized.removePrefix("lib/")}",
        )
    }

    private fun readPubspecPackageName(root: Path): String? {
        val pubspec = root.resolve("pubspec.yaml")
        if (!pubspec.isRegularFile()) {
            return null
        }

        val content = runCatching { Files.readString(pubspec, StandardCharsets.UTF_8) }.getOrDefault("")
        return readSimpleYamlScalar(content, "name")
    }

    private fun normalizeWorkspacePath(value: String): String? {
        val normalized = value
            .trim()
            .trim('\'', '"')
            .replace('\\', '/')
            .removePrefix("./")
            .trimStart('/')

        return normalized.ifBlank { null }
    }

    private fun readJsonObject(path: Path): JsonObject? {
        try {
            if (!path.exists()) {
                Files.createDirectories(path.parent)
                Files.writeString(path, "{\n}\n", StandardCharsets.UTF_8)
            }

            val content = Files.readString(path, StandardCharsets.UTF_8)
            val parsed: JsonElement = JsonParser.parseString(content)
            if (!parsed.isJsonObject) {
                Messages.showErrorDialog(project, "翻译文件不是 JSON 对象: ${path.name}", "Slang Flutter Helper")
                return null
            }

            return parsed.asJsonObject
        } catch (error: Exception) {
            Messages.showErrorDialog(project, "读取翻译文件失败: ${error.message ?: error}", "Slang Flutter Helper")
            return null
        }
    }

    private fun writeJsonObject(path: Path, jsonObject: JsonObject) {
        try {
            Files.createDirectories(path.parent)
            val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
            Files.writeString(path, gson.toJson(jsonObject) + "\n", StandardCharsets.UTF_8)
            ApplicationManager.getApplication().invokeLater {
                LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
            }
        } catch (error: IOException) {
            Messages.showErrorDialog(project, "写入翻译文件失败: ${error.message ?: error}", "Slang Flutter Helper")
        }
    }

    private fun createUniqueKey(existing: JsonObject, baseKey: String): String {
        var index = 2
        var key = "${baseKey}_$index"
        while (existing.has(key)) {
            index += 1
            key = "${baseKey}_$index"
        }
        return key
    }

    private fun projectRoot(): Path? {
        val basePath = project.basePath
        if (basePath.isNullOrBlank()) {
            Messages.showWarningDialog(project, "请先打开 Flutter 项目目录。", "Slang Flutter Helper")
            return null
        }
        return Path.of(basePath)
    }
}
