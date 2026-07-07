package com.kian.slanghelper.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service

@Service(Service.Level.APP)
@State(name = "SlangHelperSettings", storages = [Storage("slang-helper.xml")])
class SlangHelperSettings : PersistentStateComponent<SlangHelperSettings.State> {
    data class State(
        var callPrefix: String = DEFAULT_CALL_PREFIX,
        var translationFile: String = "",
        var generatedFile: String = "",
        var slangCommand: String = "",
        var accessorCase: String = ACCESSOR_KEY,
        var autoImportGeneratedFile: Boolean = true,
        var runSlangAfterAdd: Boolean = true,
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    fun snapshot(): State {
        val trimmedPrefix = state.callPrefix.trim().ifEmpty { DEFAULT_CALL_PREFIX }
        val case = if (state.accessorCase == ACCESSOR_CAMEL) ACCESSOR_CAMEL else ACCESSOR_KEY
        return state.copy(
            callPrefix = trimmedPrefix,
            translationFile = state.translationFile.trim(),
            generatedFile = state.generatedFile.trim(),
            slangCommand = state.slangCommand.trim(),
            accessorCase = case,
        )
    }

    companion object {
        const val DEFAULT_CALL_PREFIX = "Translations.of(context)"
        const val ACCESSOR_KEY = "key"
        const val ACCESSOR_CAMEL = "camel"

        fun getInstance(): SlangHelperSettings = service()
    }
}
