package com.kian.slanghelper.settings

import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JPanel

class SlangHelperConfigurable : Configurable {
    private val settings = SlangHelperSettings.getInstance()

    private var panel: JPanel? = null
    private var callPrefixField: JBTextField? = null
    private var translationFileField: JBTextField? = null
    private var generatedFileField: JBTextField? = null
    private var slangCommandField: JBTextField? = null
    private var accessorCaseCombo: JComboBox<String>? = null
    private var autoImportCheckBox: JBCheckBox? = null
    private var runSlangCheckBox: JBCheckBox? = null

    override fun getDisplayName(): String = "Slang Flutter Helper"

    override fun createComponent(): JComponent {
        val current = settings.snapshot()
        val callPrefix = JBTextField(current.callPrefix)
        val translationFile = JBTextField(current.translationFile)
        val generatedFile = JBTextField(current.generatedFile)
        val slangCommand = JBTextField(current.slangCommand)
        val accessorCase = JComboBox(arrayOf(SlangHelperSettings.ACCESSOR_KEY, SlangHelperSettings.ACCESSOR_CAMEL))
        accessorCase.selectedItem = current.accessorCase
        val autoImport = JBCheckBox("Automatically import generated slang Dart file", current.autoImportGeneratedFile)
        val runSlang = JBCheckBox("Run slang generator after adding translation", current.runSlangAfterAdd)

        callPrefixField = callPrefix
        translationFileField = translationFile
        generatedFileField = generatedFile
        slangCommandField = slangCommand
        accessorCaseCombo = accessorCase
        autoImportCheckBox = autoImport
        runSlangCheckBox = runSlang

        panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Call prefix:"), callPrefix, 1, false)
            .addLabeledComponent(JBLabel("Translation file:"), translationFile, 1, false)
            .addLabeledComponent(JBLabel("Generated file:"), generatedFile, 1, false)
            .addLabeledComponent(JBLabel("Slang command:"), slangCommand, 1, false)
            .addLabeledComponent(JBLabel("Accessor case:"), accessorCase, 1, false)
            .addComponent(autoImport, 1)
            .addComponent(runSlang, 1)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        return panel!!
    }

    override fun isModified(): Boolean {
        val current = settings.snapshot()
        return callPrefixField?.text?.trim() != current.callPrefix ||
            translationFileField?.text?.trim() != current.translationFile ||
            generatedFileField?.text?.trim() != current.generatedFile ||
            slangCommandField?.text?.trim() != current.slangCommand ||
            accessorCaseCombo?.selectedItem != current.accessorCase ||
            autoImportCheckBox?.isSelected != current.autoImportGeneratedFile ||
            runSlangCheckBox?.isSelected != current.runSlangAfterAdd
    }

    override fun apply() {
        val state = settings.state
        state.callPrefix = callPrefixField?.text?.trim().orEmpty().ifEmpty { SlangHelperSettings.DEFAULT_CALL_PREFIX }
        state.translationFile = translationFileField?.text?.trim().orEmpty()
        state.generatedFile = generatedFileField?.text?.trim().orEmpty()
        state.slangCommand = slangCommandField?.text?.trim().orEmpty()
        state.accessorCase = accessorCaseCombo?.selectedItem as? String ?: SlangHelperSettings.ACCESSOR_KEY
        state.autoImportGeneratedFile = autoImportCheckBox?.isSelected == true
        state.runSlangAfterAdd = runSlangCheckBox?.isSelected == true
    }

    override fun reset() {
        val current = settings.snapshot()
        callPrefixField?.text = current.callPrefix
        translationFileField?.text = current.translationFile
        generatedFileField?.text = current.generatedFile
        slangCommandField?.text = current.slangCommand
        accessorCaseCombo?.selectedItem = current.accessorCase
        autoImportCheckBox?.isSelected = current.autoImportGeneratedFile
        runSlangCheckBox?.isSelected = current.runSlangAfterAdd
    }

    override fun disposeUIResources() {
        panel = null
        callPrefixField = null
        translationFileField = null
        generatedFileField = null
        slangCommandField = null
        accessorCaseCombo = null
        autoImportCheckBox = null
        runSlangCheckBox = null
    }
}
