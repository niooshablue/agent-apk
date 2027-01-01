package ir.tino.assistant.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.tino.assistant.TinoApplication
import ir.tino.assistant.assistant.EngineState
import ir.tino.assistant.data.AssistantSettings
import ir.tino.assistant.data.ChatMessage
import ir.tino.assistant.service.WakeWordService
import ir.tino.assistant.system.PermissionUtils
import ir.tino.assistant.system.TinoPermission
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TinoUiState(
    val engine: EngineState = EngineState(),
    val settings: AssistantSettings = AssistantSettings(),
    val history: List<ChatMessage> = emptyList(),
    val loaded: Boolean = false
)

class TinoViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TinoApplication
    private val container = app.container
    private val engine = container.engine

    val uiState: StateFlow<TinoUiState> = combine(
        engine.state,
        container.settingsRepository.settings,
        container.historyRepository.history
    ) { engineState, settings, history ->
        TinoUiState(
            engine = engineState,
            settings = settings,
            history = history,
            loaded = true
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TinoUiState(engine = engine.state.value)
    )

    fun startListening() = engine.startManualListening()

    fun stopInteraction() = engine.stopInteraction()

    fun submitText(text: String) = engine.submitTextCommand(text)

    fun onChoiceSelected(choiceId: String) = engine.onChoiceSelected(choiceId)

    fun setAppVisible(visible: Boolean) = engine.setAppVisible(visible)

    fun enableWakeWord() {
        viewModelScope.launch { container.settingsRepository.setWakeWordEnabled(true) }
        runCatching { WakeWordService.start(app) }.onFailure {
            viewModelScope.launch {
                container.settingsRepository.setWakeWordEnabled(false)
                engine.reportServiceError("فعال‌سازی گوش دادن پس‌زمینه ممکن نشد. دوباره تلاش کنید.")
            }
        }
    }

    fun disableWakeWord() {
        viewModelScope.launch { container.settingsRepository.setWakeWordEnabled(false) }
        runCatching { WakeWordService.stop(app) }
    }

    fun resumeWakeIfNeeded() {
        viewModelScope.launch {
            val currentSettings = container.settingsRepository.settings.first()
            if (currentSettings.wakeWordEnabled &&
                PermissionUtils.isGranted(app, TinoPermission.RECORD_AUDIO)
            ) {
                runCatching { WakeWordService.start(app) }.onFailure {
                    container.settingsRepository.setWakeWordEnabled(false)
                    engine.reportServiceError("فعال‌سازی گوش دادن پس‌زمینه ممکن نشد. دوباره تلاش کنید.")
                }
            }
        }
    }

    fun setSpeakReplies(value: Boolean) {
        viewModelScope.launch { container.settingsRepository.setSpeakReplies(value) }
    }

    fun setConversationMode(value: Boolean) {
        viewModelScope.launch { container.settingsRepository.setConversationMode(value) }
    }

    fun setSpeechRate(value: Float) {
        viewModelScope.launch { container.settingsRepository.setSpeechRate(value) }
    }

    fun setThemeMode(value: String) {
        viewModelScope.launch { container.settingsRepository.setThemeMode(value) }
    }

    fun setTtsLanguage(value: String) {
        viewModelScope.launch { container.settingsRepository.setTtsLanguage(value) }
    }

    fun refreshPersianTts() {
        engine.refreshPersianTts()
    }

    fun completeOnboarding() {
        viewModelScope.launch { container.settingsRepository.setOnboardingDone(true) }
    }

    fun clearHistory() {
        viewModelScope.launch { container.historyRepository.clear() }
    }

    fun copyCode(code: String): Boolean {
        return runCatching {
            val clipboard = app.getSystemService(ClipboardManager::class.java) ?: return@runCatching false
            clipboard.setPrimaryClip(ClipData.newPlainText("کد تأیید تینو", code))
            true
        }.getOrDefault(false)
    }
}
