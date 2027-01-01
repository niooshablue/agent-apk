package ir.tino.assistant.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.SmsManager
import ir.tino.assistant.data.AssistantSettings
import ir.tino.assistant.data.ChatChoice
import ir.tino.assistant.data.ChatMessage
import ir.tino.assistant.data.HistoryRepository
import ir.tino.assistant.data.LocalizedText
import ir.tino.assistant.data.SettingsRepository
import ir.tino.assistant.nlu.CommandIntent
import ir.tino.assistant.nlu.CommandParser
import ir.tino.assistant.nlu.OtpExtractor
import ir.tino.assistant.service.WakeWordService
import ir.tino.assistant.system.AppLauncher
import ir.tino.assistant.system.AudioTrack
import ir.tino.assistant.system.CallHelper
import ir.tino.assistant.system.CallNotificationHelper
import ir.tino.assistant.system.CallOutcome
import ir.tino.assistant.system.ContactCandidate
import ir.tino.assistant.system.ContactLookupResult
import ir.tino.assistant.system.ContactResolver
import ir.tino.assistant.system.MusicHelper
import ir.tino.assistant.system.PermissionUtils
import ir.tino.assistant.system.SmsHelper
import ir.tino.assistant.system.SmsSendResult
import ir.tino.assistant.system.TinoPermission
import ir.tino.assistant.util.PersianDateTime
import ir.tino.assistant.util.PersianText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

enum class AssistantStatus { IDLE, STANDBY, LISTENING, PROCESSING, SPEAKING, ERROR }
enum class ReplyLang { FA, EN }

data class EngineState(
    val status: AssistantStatus = AssistantStatus.IDLE,
    val message: String = EngineMessages.IDLE.fa,
    val partial: String = "",
    val amplitude: Float = 0f,
    val wakeServiceRunning: Boolean = false,
    val persianTtsAvailable: Boolean = true,
    val replyLangEn: Boolean = false
)

object EngineMessages {
    val IDLE = LocalizedText(
        "برای شروع، میکروفون را لمس کنید یا دستور را بنویسید.",
        "To start, tap the microphone or type a command."
    )
    val STANDBY = LocalizedText(
        "کافی است بگویید «تینو» تا فعال شوم.",
        "Just say “Tino” to activate me."
    )
    val LISTENING = LocalizedText(
        "دستورتان را بفرمایید.",
        "Go ahead, I'm listening."
    )
    val THINKING = LocalizedText(
        "در حال پردازش دستور…",
        "Processing your command…"
    )
    val SPEAKING = LocalizedText(
        "در حال خواندن پاسخ برای شما…",
        "Reading your reply…"
    )
}

private enum class ListenPurpose { NONE, WAKE, COMMAND }
private enum class SessionSource { NONE, MANUAL, WAKE }
private enum class SpeechLang { AUTO, PERSIAN, ENGLISH }

private data class PendingOption(val id: String, val candidate: ContactCandidate)

private sealed interface PendingAction {
    data class CallChoice(val options: List<PendingOption>) : PendingAction
    data class SmsChoice(val options: List<PendingOption>, val message: String) : PendingAction
    data class ConfirmSms(
        val contact: ContactCandidate,
        val text: String,
        val confirmId: String,
        val cancelId: String
    ) : PendingAction
    data class AskSmsText(val contact: ContactCandidate) : PendingAction
}

class AssistantEngine(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val contactResolver = ContactResolver(appContext)
    private val smsHelper = SmsHelper(appContext)
    private val callHelper = CallHelper(appContext)
    private val callNotificationHelper = CallNotificationHelper(appContext)
    private val musicHelper = MusicHelper(appContext)
    private val appLauncher = AppLauncher(appContext)

    private var settings = AssistantSettings()
    private var serviceActive = false
    private var appVisible = false
    private var widgetSession = false
    private var persianTtsAvailable = true
    private var englishTtsAvailable = true

    private var purpose = ListenPurpose.NONE
    private var sessionSource = SessionSource.NONE
    private var isFollowUp = false
    private var pendingAction: PendingAction? = null

    private var recognizer: SpeechRecognizer? = null
    private var listenToken = 0
    private var recognizerStartJob: Job? = null
    private var restartJob: Job? = null
    private var standbyJob: Job? = null
    private var watchdogJob: Job? = null
    private var operationJob: Job? = null

    // Text-to-speech state
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsFailed = false
    private var ttsInitializing = false
    private var activeUtteranceId: String? = null
    private var pendingSpeechText: String? = null
    private var pendingSpeechLang = SpeechLang.AUTO
    private var speechGeneration = 0
    private var onSpeechFinished: (() -> Unit)? = null
    private var activeSpeechJob: Job? = null

    init {
        ensureTts()
        scope.launch {
            settingsRepository.settings.collect { newSettings ->
                settings = newSettings
                if (ttsReady) {
                    runCatching { tts?.setSpeechRate(newSettings.speechRate.coerceIn(0.6f, 1.6f)) }
                }
                _state.update { it.copy(replyLangEn = replyLang == ReplyLang.EN) }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    fun setAppVisible(visible: Boolean) {
        appVisible = visible
        if (visible) {
            widgetSession = false
        }
        if (visible && ttsFailed) {
            // Try again after the user comes back, for example after installing a TTS engine.
            ttsFailed = false
            tts?.let { old -> runCatching { old.shutdown() } }
            tts = null
            ensureTts()
        }
        // Leaving the app must never keep a manual command recognizer open.
        // If the wake service is on, go back to listening for the wake word.
        if (!visible && purpose == ListenPurpose.COMMAND) {
            purpose = ListenPurpose.NONE
            cancelScheduledListening()
            cancelRecognizer()
            cancelSpeech()
            sessionSource = SessionSource.NONE
            isFollowUp = false
            if (serviceActive) {
                _state.update {
                    it.copy(
                        status = AssistantStatus.STANDBY,
                        message = EngineMessages.STANDBY.resolved(),
                        partial = "",
                        amplitude = 0f
                    )
                }
                scheduleStandbyListening(250)
            } else {
                _state.update {
                    it.copy(
                        status = AssistantStatus.IDLE,
                        message = EngineMessages.IDLE.resolved(),
                        partial = "",
                        amplitude = 0f
                    )
                }
            }
        }
    }

    fun onWakeServiceStarted() {
        serviceActive = true
        _state.update { it.copy(wakeServiceRunning = true) }
        val currentStatus = _state.value.status
        if (purpose == ListenPurpose.NONE && standbyJob?.isActive != true &&
            (currentStatus == AssistantStatus.IDLE || currentStatus == AssistantStatus.STANDBY || currentStatus == AssistantStatus.ERROR)
        ) {
            sessionSource = SessionSource.NONE
            enterStandbyAsync(150)
        }
    }

    fun onWakeServiceStopped() {
        serviceActive = false
        widgetSession = false
        _state.update { it.copy(wakeServiceRunning = false) }
        if (purpose == ListenPurpose.WAKE || _state.value.status == AssistantStatus.STANDBY) {
            purpose = ListenPurpose.NONE
            cancelScheduledListening()
            cancelRecognizer()
            sessionSource = SessionSource.NONE
            _state.update {
                it.copy(
                    status = AssistantStatus.IDLE,
                    message = EngineMessages.IDLE.resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
        }
    }

    fun reportServiceError(message: String) {
        val status = _state.value.status
        if (status == AssistantStatus.IDLE || status == AssistantStatus.STANDBY || status == AssistantStatus.ERROR) {
            purpose = ListenPurpose.NONE
            cancelScheduledListening()
            cancelRecognizer()
            _state.update {
                it.copy(status = AssistantStatus.ERROR, message = message, partial = "", amplitude = 0f)
            }
        }
    }

    fun startManualListening() {
        if (!PermissionUtils.isGranted(appContext, TinoPermission.RECORD_AUDIO)) {
            handleMicPermissionLost()
            return
        }
        operationJob?.cancel()
        operationJob = null
        cancelSpeech()
        pendingAction = null
        sessionSource = SessionSource.MANUAL
        isFollowUp = false
        purpose = ListenPurpose.NONE
        beginListening(ListenPurpose.COMMAND, isFollowUp = false)
    }

    /** Starts a one-off background listening session requested from the home-screen widget. */
    fun startWidgetListening() {
        widgetSession = true
        startManualListening()
    }

    /** Retries installing Persian voice data; the engine downloads it from the internet. */
    fun refreshPersianTts() {
        val engine = tts
        if (engine == null || !ttsReady) {
            ttsFailed = false
            ensureTts()
            return
        }
        if (isPersianVoiceAvailable(engine)) {
            persianTtsAvailable = true
            _state.update { it.copy(persianTtsAvailable = true, replyLangEn = replyLang == ReplyLang.EN) }
            return
        }
        requestPersianVoiceDownload()
    }

    fun stopInteraction() {
        operationJob?.cancel()
        operationJob = null
        cancelSpeech()
        pendingAction = null
        purpose = ListenPurpose.NONE
        cancelScheduledListening()
        cancelRecognizer()
        sessionSource = SessionSource.NONE
        isFollowUp = false
        widgetSession = false
        if (serviceActive) {
            _state.update {
                it.copy(
                    status = AssistantStatus.STANDBY,
                    message = localize(
                        "گفتگو متوقف شد. برای شروع دوباره بگویید «تینو».",
                        "Conversation stopped. Say “Tino” to start again."
                    ).resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
            scheduleStandbyListening(900)
        } else {
            _state.update {
                it.copy(
                    status = AssistantStatus.IDLE,
                    message = localize(
                        "گفتگو متوقف شد. هر وقت خواستید دوباره شروع کنید.",
                        "Conversation stopped. Tap the microphone whenever you want to start again."
                    ).resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
        }
    }

    fun submitTextCommand(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        operationJob?.cancel()
        operationJob = null
        cancelSpeech()
        purpose = ListenPurpose.NONE
        cancelScheduledListening()
        cancelRecognizer()
        sessionSource = SessionSource.MANUAL
        isFollowUp = false
        handleUserCommand(text, SessionSource.MANUAL)
    }

    fun onChoiceSelected(choiceId: String) {
        val pending = pendingAction ?: return
        val exists = when (pending) {
            is PendingAction.CallChoice -> pending.options.any { it.id == choiceId }
            is PendingAction.SmsChoice -> pending.options.any { it.id == choiceId }
            is PendingAction.ConfirmSms -> choiceId == pending.confirmId || choiceId == pending.cancelId
            is PendingAction.AskSmsText -> false
        }
        if (!exists) return
        // Clear the pending action now so a fast double tap cannot run it twice.
        pendingAction = null

        cancelSpeech()
        purpose = ListenPurpose.NONE
        cancelScheduledListening()
        cancelRecognizer()
        operationJob?.cancel()
        sessionSource = SessionSource.MANUAL
        isFollowUp = false

        val userLabel = when {
            pending is PendingAction.ConfirmSms && choiceId == pending.confirmId -> localize("بله، ارسال کن", "Yes, send").resolved()
            pending is PendingAction.ConfirmSms && choiceId == pending.cancelId -> localize("لغو", "Cancel").resolved()
            pending is PendingAction.CallChoice ->
                pending.options.firstOrNull { it.id == choiceId }?.let { choiceLabel(it.candidate) }
                    ?: localize("انتخاب", "Select").resolved()
            pending is PendingAction.SmsChoice ->
                pending.options.firstOrNull { it.id == choiceId }?.let { choiceLabel(it.candidate) }
                    ?: localize("انتخاب", "Select").resolved()
            else -> localize("انتخاب", "Select").resolved()
        }
        addMessage(ChatMessage(id = UUID.randomUUID().toString(), role = "user", text = userLabel))
        _state.update {
            it.copy(status = AssistantStatus.PROCESSING, message = EngineMessages.THINKING.resolved(), partial = "", amplitude = 0f)
        }

        operationJob = scope.launch {
            when (pending) {
                is PendingAction.CallChoice -> {
                    val option = pending.options.firstOrNull { it.id == choiceId } ?: return@launch
                    pendingAction = null
                    startCall(option.candidate)
                }
                is PendingAction.SmsChoice -> {
                    val option = pending.options.firstOrNull { it.id == choiceId } ?: return@launch
                    val confirm = newConfirm(option.candidate, pending.message)
                    askSmsConfirm(confirm)
                }
                is PendingAction.ConfirmSms -> {
                    if (choiceId == pending.confirmId) {
                        pendingAction = null
                        sendSmsAndRespond(pending.contact, pending.text)
                    } else {
                        pendingAction = null
                        respond(
                            text = localize("ارسال پیام لغو شد.", "The message was not sent."),
                            speech = localize("باشد، ارسال پیام لغو شد.", "Okay, the message was cancelled."),
                            kind = "ack",
                            followUp = true
                        )
                    }
                }
                is PendingAction.AskSmsText -> Unit
            }
        }
    }

    // ---------------------------------------------------------------------
    // Reply language
    // ---------------------------------------------------------------------

    private val replyLang: ReplyLang
        get() = when (settings.ttsLanguage) {
            "en" -> ReplyLang.EN
            "fa" -> if (persianTtsAvailable || !englishTtsAvailable) ReplyLang.FA else ReplyLang.EN
            else -> if (persianTtsAvailable) ReplyLang.FA else ReplyLang.EN
        }

    private fun localize(fa: String, en: String) = LocalizedText(fa, en)

    private fun LocalizedText.resolved(): String = if (replyLang == ReplyLang.EN) en else fa

    // ---------------------------------------------------------------------
    // Text-to-speech
    // ---------------------------------------------------------------------

    private fun ensureTts() {
        if (tts != null || ttsInitializing || ttsFailed) return
        ttsInitializing = true
        val created = runCatching {
            TextToSpeech(appContext) { status -> mainHandler.post { handleTtsInit(status) } }
        }.getOrNull()
        if (created == null) {
            ttsInitializing = false
            ttsFailed = true
            persianTtsAvailable = false
            englishTtsAvailable = false
            _state.update { it.copy(persianTtsAvailable = false, replyLangEn = replyLang == ReplyLang.EN) }
        } else {
            tts = created
        }
    }

    private fun handleTtsInit(status: Int) {
        ttsInitializing = false
        val engine = tts
        if (status == TextToSpeech.SUCCESS && engine != null) {
            ttsReady = true
            engine.setOnUtteranceProgressListener(ttsListener)
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            runCatching { engine.setAudioAttributes(attributes) }
            runCatching { engine.setSpeechRate(settings.speechRate.coerceIn(0.6f, 1.6f)) }
            persianTtsAvailable = isPersianVoiceAvailable(engine)
            englishTtsAvailable = isEnglishVoiceAvailable(engine)
            _state.update {
                it.copy(persianTtsAvailable = persianTtsAvailable, replyLangEn = replyLang == ReplyLang.EN)
            }
            if (!persianTtsAvailable) {
                requestPersianVoiceDownload()
            }
            val pending = pendingSpeechText
            if (pending != null) {
                pendingSpeechText = null
                startUtterance(speechGeneration, pending, pendingSpeechLang)
            }
        } else {
            ttsFailed = true
            ttsReady = false
            persianTtsAvailable = false
            englishTtsAvailable = false
            runCatching { engine?.shutdown() }
            tts = null
            _state.update { it.copy(persianTtsAvailable = false, replyLangEn = replyLang == ReplyLang.EN) }
            val hadPending = pendingSpeechText != null
            pendingSpeechText = null
            if (hadPending) {
                val gen = speechGeneration
                activeSpeechJob?.cancel()
                activeSpeechJob = scope.launch {
                    delay(120)
                    finishSpeech(gen)
                }
            }
        }
    }

    private fun isPersianVoiceAvailable(engine: TextToSpeech): Boolean {
        val voices = runCatching { engine.voices }.getOrDefault(emptySet())
        val hasPersianVoice = voices.any { voice ->
            voice.locale.language.equals("fa", ignoreCase = true) ||
                voice.name.contains("fa", ignoreCase = true)
        }
        if (hasPersianVoice) return true
        val candidates = listOf(Locale.forLanguageTag("fa-IR"), Locale.forLanguageTag("fa"))
        return candidates.any { locale ->
            runCatching { engine.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
        }
    }

    private fun isEnglishVoiceAvailable(engine: TextToSpeech): Boolean {
        val result = runCatching { engine.isLanguageAvailable(Locale.US) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return result >= TextToSpeech.LANG_AVAILABLE
    }

    private fun requestPersianVoiceDownload() {
        val engine = tts ?: return
        if (!ttsReady) return
        val locale = Locale.forLanguageTag("fa-IR")
        val result = runCatching { engine.isLanguageAvailable(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA) {
            // Some engines (for example Google TTS) download missing voice data from the internet.
            runCatching { engine.setLanguage(locale) }
            schedulePersianAvailabilityRecheck()
        }
    }

    private fun schedulePersianAvailabilityRecheck() {
        scope.launch {
            delay(8000)
            recheckPersianAvailability()
            delay(12000)
            recheckPersianAvailability()
        }
    }

    private fun recheckPersianAvailability() {
        val engine = tts ?: return
        if (!ttsReady || persianTtsAvailable) return
        if (isPersianVoiceAvailable(engine)) {
            persianTtsAvailable = true
            _state.update {
                it.copy(persianTtsAvailable = true, replyLangEn = replyLang == ReplyLang.EN)
            }
        }
    }

    private val ttsListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            handleUtteranceEnded(utteranceId)
        }

        override fun onError(utteranceId: String?) {
            handleUtteranceEnded(utteranceId)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            handleUtteranceEnded(utteranceId)
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) = Unit
    }

    private fun handleUtteranceEnded(utteranceId: String?) {
        mainHandler.post {
            if (utteranceId != null && utteranceId == activeUtteranceId) {
                val generation = utteranceId.substringAfterLast('-').toIntOrNull() ?: return@post
                finishSpeech(generation)
            }
        }
    }

    private fun resolveLocale(engine: TextToSpeech, lang: SpeechLang, text: String): Locale? {
        val wantsPersian = when (lang) {
            SpeechLang.PERSIAN -> true
            SpeechLang.ENGLISH -> false
            SpeechLang.AUTO -> PersianText.hasPersian(text)
        }
        if (wantsPersian) {
            val candidates = listOf(Locale.forLanguageTag("fa-IR"), Locale.forLanguageTag("fa"))
            for (locale in candidates) {
                val result = runCatching { engine.isLanguageAvailable(locale) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (result >= TextToSpeech.LANG_AVAILABLE) return locale
            }
            return null
        }
        val english = Locale.US
        val result = runCatching { engine.isLanguageAvailable(english) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return if (result >= TextToSpeech.LANG_AVAILABLE) english else Locale.getDefault()
    }

    private fun cancelSpeech() {
        speechGeneration++
        onSpeechFinished = null
        pendingSpeechText = null
        activeUtteranceId = null
        pendingSpeechLang = SpeechLang.AUTO
        val job = activeSpeechJob
        activeSpeechJob = null
        job?.cancel()
        runCatching { tts?.stop() }
    }

    private fun speakAndThen(
        text: String,
        lang: SpeechLang,
        force: Boolean = false,
        onDone: () -> Unit
    ) {
        cancelSpeech()
        val generation = speechGeneration
        onSpeechFinished = onDone
        if (text.isBlank() || (!settings.speakReplies && !force)) {
            activeSpeechJob = scope.launch {
                delay(180)
                finishSpeech(generation)
            }
            return
        }
        _state.update {
            it.copy(
                status = AssistantStatus.SPEAKING,
                message = EngineMessages.SPEAKING.resolved(),
                partial = "",
                amplitude = 0f
            )
        }
        ensureTts()
        when {
            ttsReady -> startUtterance(generation, text, lang)
            ttsFailed -> {
                activeSpeechJob = scope.launch {
                    delay(150)
                    finishSpeech(generation)
                }
            }
            else -> {
                pendingSpeechText = text
                pendingSpeechLang = lang
                activeSpeechJob = scope.launch {
                    delay(4000)
                    if (speechGeneration == generation && onSpeechFinished != null) {
                        pendingSpeechText = null
                        finishSpeech(generation)
                    }
                }
            }
        }
    }

    private fun startUtterance(generation: Int, text: String, lang: SpeechLang) {
        if (generation != speechGeneration) return
        val engine = tts
        if (engine == null || !ttsReady) {
            finishSpeech(generation)
            return
        }
        val previousJob = activeSpeechJob
        activeSpeechJob = null
        previousJob?.cancel()

        val locale = resolveLocale(engine, lang, text)
        if (locale == null) {
            // The requested language has no voice data; the reply text stays on screen.
            finishSpeech(generation)
            return
        }
        val languageResult = runCatching { engine.setLanguage(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA) {
            // Trigger a download of the missing voice data (internet) and re-check later.
            runCatching { engine.setLanguage(locale) }
            schedulePersianAvailabilityRecheck()
            finishSpeech(generation)
            return
        }
        if (languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { engine.setLanguage(Locale.getDefault()) }
        }
        runCatching { engine.setSpeechRate(settings.speechRate.coerceIn(0.6f, 1.6f)) }

        val utteranceId = "tino-$generation"
        activeUtteranceId = utteranceId
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        // Some TTS engines reject or drop text longer than the engine limit (for example a long SMS).
        val maxLength = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(4000)
        val safeText = if (text.length > maxLength) text.take(maxLength) else text
        val result = runCatching {
            engine.speak(safeText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)

        if (result == TextToSpeech.ERROR) {
            finishSpeech(generation)
        } else {
            // Safety net if an engine never calls onDone.
            activeSpeechJob = scope.launch {
                delay(60000)
                if (activeUtteranceId == utteranceId) finishSpeech(generation)
            }
        }
    }

    private fun finishSpeech(generation: Int) {
        if (generation != speechGeneration) return
        val callback = onSpeechFinished ?: return
        onSpeechFinished = null
        activeUtteranceId = null
        pendingSpeechText = null
        val job = activeSpeechJob
        activeSpeechJob = null
        job?.cancel()
        callback()
    }

    // ---------------------------------------------------------------------
    // Speech recognition
    // ---------------------------------------------------------------------

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) return null
        val created = runCatching {
            SpeechRecognizer.createSpeechRecognizer(appContext).also {
                it.setRecognitionListener(recognitionListener)
            }
        }.getOrNull()
        recognizer = created
        return created
    }

    private fun destroyRecognizer() {
        val current = recognizer
        recognizer = null
        runCatching { current?.destroy() }
    }

    private fun cancelRecognizer() {
        runCatching { recognizer?.cancel() }
    }

    private fun cancelScheduledListening() {
        listenToken++
        recognizerStartJob?.cancel()
        recognizerStartJob = null
        restartJob?.cancel()
        restartJob = null
        standbyJob?.cancel()
        standbyJob = null
        watchdogJob?.cancel()
        watchdogJob = null
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.update { it.copy(amplitude = 0f) }
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (purpose == ListenPurpose.COMMAND || purpose == ListenPurpose.WAKE) {
                val normalized = ((rmsdB + 2f) / 14f).coerceIn(0f, 1f)
                _state.update { it.copy(amplitude = normalized) }
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (purpose == ListenPurpose.COMMAND) {
                _state.update {
                    it.copy(amplitude = 0f, message = localize("در حال پردازش گفتار…", "Processing speech…").resolved())
                }
            }
        }

        override fun onError(error: Int) {
            handleRecognizerError(error)
        }

        override fun onResults(results: Bundle?) {
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            handleRecognitionResults(list)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            handlePartialResults(list)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun buildRecognizerIntent(isWake: Boolean): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (isWake) 5000L else 1400L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (isWake) 3500L else 1000L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                if (isWake) 1500L else 700L
            )
        }
    }

    private fun beginListening(newPurpose: ListenPurpose, isFollowUp: Boolean) {
        if (newPurpose == ListenPurpose.WAKE && !serviceActive) return
        if (!PermissionUtils.isGranted(appContext, TinoPermission.RECORD_AUDIO)) {
            handleMicPermissionLost()
            return
        }
        cancelScheduledListening()
        purpose = newPurpose
        this.isFollowUp = isFollowUp
        val token = ++listenToken
        _state.update {
            it.copy(
                status = if (newPurpose == ListenPurpose.WAKE) AssistantStatus.STANDBY else AssistantStatus.LISTENING,
                message = (if (newPurpose == ListenPurpose.WAKE) EngineMessages.STANDBY else EngineMessages.LISTENING).resolved(),
                partial = "",
                amplitude = 0f
            )
        }
        val currentRecognizer = ensureRecognizer()
        if (currentRecognizer == null) {
            purpose = ListenPurpose.NONE
            handleRecognizerUnavailable()
            return
        }
        runCatching { currentRecognizer.cancel() }

        recognizerStartJob = scope.launch {
            delay(150)
            if (token != listenToken || purpose != newPurpose) return@launch
            val activeRecognizer = ensureRecognizer()
            if (activeRecognizer == null) {
                purpose = ListenPurpose.NONE
                handleRecognizerUnavailable()
                return@launch
            }
            val started = runCatching {
                activeRecognizer.startListening(buildRecognizerIntent(newPurpose == ListenPurpose.WAKE))
            }.isSuccess
            if (!started) {
                purpose = ListenPurpose.NONE
                destroyRecognizer()
                scheduleListeningRestart(newPurpose, isFollowUp, 600)
                return@launch
            }
            watchdogJob?.cancel()
            watchdogJob = scope.launch {
                delay(if (newPurpose == ListenPurpose.WAKE) 120000L else 30000L)
                if (token == listenToken && purpose == newPurpose) {
                    purpose = ListenPurpose.NONE
                    cancelRecognizer()
                    if (newPurpose == ListenPurpose.WAKE) {
                        scheduleListeningRestart(ListenPurpose.WAKE, false, 300)
                    } else {
                        handleCommandError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    }
                }
            }
        }
    }

    private fun scheduleListeningRestart(target: ListenPurpose, followUp: Boolean, delayMs: Long) {
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(delayMs)
            if (purpose != ListenPurpose.NONE) return@launch
            if (target == ListenPurpose.WAKE && !serviceActive) return@launch
            if (target == ListenPurpose.WAKE && isInPhoneCall()) {
                scheduleListeningRestart(ListenPurpose.WAKE, false, 2500)
                return@launch
            }
            if (!PermissionUtils.isGranted(appContext, TinoPermission.RECORD_AUDIO)) {
                handleMicPermissionLost()
                return@launch
            }
            restartJob = null
            beginListening(target, followUp)
        }
    }

    private fun handlePartialResults(list: List<String>) {
        val text = list.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (text.isBlank()) return
        when (purpose) {
            ListenPurpose.WAKE -> if (PersianText.containsWakeWord(text)) triggerWake()
            ListenPurpose.COMMAND -> _state.update { it.copy(partial = text) }
            ListenPurpose.NONE -> Unit
        }
    }

    private fun handleRecognitionResults(list: List<String>) {
        val text = list.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        when (purpose) {
            ListenPurpose.WAKE -> {
                if (PersianText.containsWakeWord(text)) {
                    triggerWake()
                } else {
                    purpose = ListenPurpose.NONE
                    _state.update { it.copy(amplitude = 0f) }
                    scheduleListeningRestart(ListenPurpose.WAKE, false, 250)
                }
            }
            ListenPurpose.COMMAND -> {
                purpose = ListenPurpose.NONE
                _state.update { it.copy(amplitude = 0f) }
                if (text.isBlank()) handleNoSpeech() else handleUserCommand(text, sessionSource)
            }
            ListenPurpose.NONE -> Unit
        }
    }

    private fun handleRecognizerError(error: Int) {
        val currentPurpose = purpose
        if (currentPurpose == ListenPurpose.NONE) return
        if (error == SpeechRecognizer.ERROR_CLIENT) return
        purpose = ListenPurpose.NONE
        _state.update { it.copy(amplitude = 0f) }
        when (currentPurpose) {
            ListenPurpose.WAKE -> handleWakeError(error)
            ListenPurpose.COMMAND -> handleCommandError(error)
            ListenPurpose.NONE -> Unit
        }
    }

    private fun handleWakeError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> handleMicPermissionLost()
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                destroyRecognizer()
                scheduleListeningRestart(ListenPurpose.WAKE, false, 400)
            }
            SpeechRecognizer.ERROR_AUDIO -> scheduleListeningRestart(ListenPurpose.WAKE, false, 3000)
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> scheduleListeningRestart(ListenPurpose.WAKE, false, 2000)
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                _state.update {
                    it.copy(
                        status = AssistantStatus.STANDBY,
                        message = localize(
                            "زبان فارسی برای تشخیص گفتار در دسترس نیست. آن را در تنظیمات سرویس صوتی اضافه کنید.",
                            "Persian speech recognition is not available. Add it in the speech service settings."
                        ).resolved()
                    )
                }
                scheduleListeningRestart(ListenPurpose.WAKE, false, 8000)
            }
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> scheduleListeningRestart(ListenPurpose.WAKE, false, 250)
            else -> scheduleListeningRestart(ListenPurpose.WAKE, false, 400)
        }
    }

    private fun handleCommandError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> handleMicPermissionLost()
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> handleNoSpeech()
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                destroyRecognizer()
                scheduleListeningRestart(ListenPurpose.COMMAND, false, 900)
            }
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> handleSpeechUnavailable(
                localize(
                    "سرویس تشخیص گفتار فارسی پاسخ نداد. اینترنت را بررسی کنید یا دستور را تایپ کنید.",
                    "The speech recognition service did not respond. Check the internet or type your command."
                ),
                addBubble = !isFollowUp
            )
            else -> handleSpeechUnavailable(
                localize(
                    "در تشخیص گفتار مشکلی پیش آمد. دوباره تلاش کنید یا دستور را تایپ کنید.",
                    "Something went wrong with speech recognition. Try again or type your command."
                ),
                addBubble = !isFollowUp
            )
        }
    }

    private fun handleNoSpeech() {
        val wasFollowUp = isFollowUp
        if (serviceActive) {
            _state.update {
                it.copy(
                    status = AssistantStatus.STANDBY,
                    message = localize(
                        "چیزی نشنیدم. برای شروع دوباره «تینو» بگویید.",
                        "I didn't catch that. Say “Tino” to start again."
                    ).resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
            scheduleStandbyListening(1300)
        } else {
            _state.update {
                it.copy(
                    status = AssistantStatus.IDLE,
                    message = localize(
                        "چیزی نشنیدم. برای تلاش دوباره میکروفون را لمس کنید.",
                        "I didn't catch that. Tap the microphone to try again."
                    ).resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
            if (!wasFollowUp) {
                addMessage(
                    ChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = "assistant",
                        text = localize(
                            "چیزی نشنیدم. دوباره امتحان کنید یا دستور را بنویسید.",
                            "I didn't catch that. Try again or type your command."
                        ).resolved(),
                        kind = "error"
                    )
                )
            }
        }
    }

    private fun handleSpeechUnavailable(message: LocalizedText, addBubble: Boolean) {
        if (addBubble) {
            addMessage(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    role = "assistant",
                    text = message.resolved(),
                    kind = "error"
                )
            )
        }
        val resolvedMessage = message.resolved()
        if (serviceActive) {
            _state.update {
                it.copy(status = AssistantStatus.STANDBY, message = resolvedMessage, partial = "", amplitude = 0f)
            }
            scheduleStandbyListening(1800)
        } else {
            _state.update {
                it.copy(
                    status = if (addBubble) AssistantStatus.ERROR else AssistantStatus.IDLE,
                    message = resolvedMessage,
                    partial = "",
                    amplitude = 0f
                )
            }
        }
    }

    private fun handleMicPermissionLost() {
        purpose = ListenPurpose.NONE
        cancelScheduledListening()
        cancelRecognizer()
        cancelSpeech()
        sessionSource = SessionSource.NONE
        widgetSession = false
        _state.update {
            it.copy(
                status = AssistantStatus.ERROR,
                message = localize(
                    "دسترسی میکروفون داده نشده است. آن را از بخش «مدیریت دسترسی‌ها» فعال کنید.",
                    "Microphone permission is not granted. Enable it in App permissions."
                ).resolved(),
                partial = "",
                amplitude = 0f
            )
        }
        if (serviceActive) {
            scope.launch { settingsRepository.setWakeWordEnabled(false) }
            WakeWordService.stop(appContext)
        }
    }

    private fun handleRecognizerUnavailable() {
        purpose = ListenPurpose.NONE
        cancelScheduledListening()
        cancelRecognizer()
        cancelSpeech()
        sessionSource = SessionSource.NONE
        widgetSession = false
        _state.update {
            it.copy(
                status = AssistantStatus.ERROR,
                message = localize(
                    "سرویس تشخیص گفتار روی این گوشی در دسترس نیست. یک سرویس تشخیص گفتار فارسی را نصب و فعال کنید.",
                    "Speech recognition is not available on this phone. Install and enable a Persian speech recognition service."
                ).resolved(),
                partial = "",
                amplitude = 0f
            )
        }
        if (serviceActive) {
            scope.launch { settingsRepository.setWakeWordEnabled(false) }
            WakeWordService.stop(appContext)
        }
    }

    private fun isInPhoneCall(): Boolean {
        val audioManager = appContext.getSystemService(AudioManager::class.java) ?: return false
        return audioManager.mode == AudioManager.MODE_IN_CALL ||
            audioManager.mode == AudioManager.MODE_IN_COMMUNICATION ||
            audioManager.mode == AudioManager.MODE_RINGTONE
    }

    private fun scheduleStandbyListening(delayMs: Long) {
        if (!serviceActive) return
        standbyJob?.cancel()
        standbyJob = scope.launch {
            delay(delayMs)
            if (!serviceActive || purpose != ListenPurpose.NONE) return@launch
            val status = _state.value.status
            if (status != AssistantStatus.STANDBY && status != AssistantStatus.IDLE && status != AssistantStatus.ERROR) {
                return@launch
            }
            if (isInPhoneCall()) {
                scheduleStandbyListening(2500)
                return@launch
            }
            standbyJob = null
            sessionSource = SessionSource.NONE
            beginListening(ListenPurpose.WAKE, isFollowUp = false)
        }
    }

    private fun enterStandbyAsync(delayMs: Long) {
        if (!serviceActive) return
        cancelScheduledListening()
        purpose = ListenPurpose.NONE
        _state.update {
            it.copy(
                status = AssistantStatus.STANDBY,
                message = EngineMessages.STANDBY.resolved(),
                partial = "",
                amplitude = 0f
            )
        }
        scheduleStandbyListening(delayMs)
    }

    private fun triggerWake() {
        if (purpose == ListenPurpose.NONE) return
        cancelScheduledListening()
        purpose = ListenPurpose.NONE
        cancelRecognizer()
        cancelSpeech()
        pendingAction = null
        sessionSource = SessionSource.WAKE
        isFollowUp = false

        addMessage(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                role = "assistant",
                text = localize("بله، در خدمتم. بفرمایید.", "Yes, I'm here. Go ahead.").resolved(),
                kind = "ack"
            )
        )
        _state.update {
            it.copy(
                status = AssistantStatus.PROCESSING,
                message = localize("تینو بیدار شد…", "Tino is awake…").resolved(),
                partial = "",
                amplitude = 0f
            )
        }
        speakAndThen(localize("بله، در خدمتم.", "Yes, I'm here.").resolved(), SpeechLang.AUTO) {
            if (serviceActive && sessionSource == SessionSource.WAKE) {
                beginListening(ListenPurpose.COMMAND, isFollowUp = true)
            } else {
                sessionSource = SessionSource.NONE
                _state.update {
                    it.copy(status = AssistantStatus.IDLE, message = EngineMessages.IDLE.resolved(), partial = "", amplitude = 0f)
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Command processing
    // ---------------------------------------------------------------------

    private fun handleUserCommand(rawText: String, source: SessionSource) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        sessionSource = source
        addMessage(ChatMessage(id = UUID.randomUUID().toString(), role = "user", text = text))
        _state.update {
            it.copy(status = AssistantStatus.PROCESSING, message = EngineMessages.THINKING.resolved(), partial = "", amplitude = 0f)
        }
        operationJob?.cancel()
        operationJob = scope.launch {
            val pending = pendingAction
            if (pending != null && resolvePending(pending, text)) return@launch
            val intent = CommandParser.parse(text)
            executeIntent(intent)
        }
    }

    private suspend fun resolvePending(pending: PendingAction, rawText: String): Boolean {
        val normalized = PersianText.normalize(rawText)
        return when (pending) {
            is PendingAction.CallChoice -> {
                val selected = findPendingOption(pending.options, normalized)
                if (selected != null) {
                    pendingAction = null
                    startCall(selected.candidate)
                    return true
                }
                if (isCancelPhrase(normalized)) {
                    pendingAction = null
                    respond(
                        text = localize("باشد، لغو شد.", "Okay, cancelled."),
                        speech = localize("باشد.", "Okay."),
                        kind = "ack",
                        followUp = true
                    )
                    return true
                }
                if (CommandParser.parse(rawText) != CommandIntent.Unknown) {
                    pendingAction = null
                    return false
                }
                promptOnly(localize("لطفاً یکی از گزینه‌ها را بگویید یا روی آن بزنید.", "Please say one of the options or tap it."))
                true
            }
            is PendingAction.SmsChoice -> {
                val selected = findPendingOption(pending.options, normalized)
                if (selected != null) {
                    val confirm = newConfirm(selected.candidate, pending.message)
                    askSmsConfirm(confirm)
                    return true
                }
                if (isCancelPhrase(normalized)) {
                    pendingAction = null
                    respond(
                        text = localize("ارسال پیام لغو شد.", "The message was not sent."),
                        speech = localize("باشد، لغو شد.", "Okay, cancelled."),
                        kind = "ack",
                        followUp = true
                    )
                    return true
                }
                if (CommandParser.parse(rawText) != CommandIntent.Unknown) {
                    pendingAction = null
                    return false
                }
                promptOnly(localize(
                    "لطفاً بگویید پیام برای کدام مخاطب ارسال شود یا روی یکی از گزینه‌ها بزنید.",
                    "Please say which contact the message should go to, or tap one of the options."
                ))
                true
            }
            is PendingAction.ConfirmSms -> {
                when {
                    isNoPhrase(normalized) -> {
                        pendingAction = null
                        respond(
                            text = localize("ارسال پیام لغو شد.", "The message was not sent."),
                            speech = localize("باشد، ارسال پیام لغو شد.", "Okay, the message was cancelled."),
                            kind = "ack",
                            followUp = true
                        )
                        true
                    }
                    isYesPhrase(normalized) -> {
                        pendingAction = null
                        sendSmsAndRespond(pending.contact, pending.text)
                        true
                    }
                    CommandParser.parse(rawText) != CommandIntent.Unknown -> {
                        pendingAction = null
                        false
                    }
                    else -> {
                        promptOnly(localize(
                            "هنوز منتظر پاسخ شما هستم. بگویید بله تا پیام ارسال شود یا خیر تا لغو شود.",
                            "I'm still waiting for your answer. Say yes to send the message or no to cancel."
                        ))
                        true
                    }
                }
            }
            is PendingAction.AskSmsText -> {
                if (isCancelPhrase(normalized)) {
                    pendingAction = null
                    respond(
                        text = localize("ارسال پیام لغو شد.", "The message was not sent."),
                        speech = localize("باشد، لغو شد.", "Okay, cancelled."),
                        kind = "ack",
                        followUp = true
                    )
                    return true
                }
                val messageText = rawText.trim()
                if (messageText.isBlank()) {
                    promptOnly(localize("متن پیام را بگویید یا بنویسید.", "Please say or type the message text."))
                } else {
                    val confirm = newConfirm(pending.contact, messageText)
                    askSmsConfirm(confirm)
                }
                true
            }
        }
    }

    private fun findPendingOption(options: List<PendingOption>, normalizedText: String): PendingOption? {
        val ordinal = parseOrdinal(normalizedText)
        if (ordinal != null && ordinal in options.indices) return options[ordinal]

        val compactText = normalizedText.replace(" ", "")
        val digits = PersianText.digitsOnly(normalizedText)
        var bestScore = 0
        var bestOption: PendingOption? = null
        var bestCount = 0

        for (option in options) {
            val compactName = PersianText.normalize(option.candidate.name).replace(" ", "")
            var score = 0
            if (compactName.isNotBlank()) {
                if (compactText == compactName) {
                    score = 100
                } else if (compactName.length >= 3 && compactText.contains(compactName)) {
                    score = 96
                } else if (compactText.length >= 3 && compactName.contains(compactText)) {
                    score = 92
                }
            }
            val numberDigits = PersianText.digitsOnly(option.candidate.number)
            if (numberDigits.length >= 4 && digits.contains(numberDigits.takeLast(6))) {
                score = maxOf(score, 94)
            }
            if (score > bestScore) {
                bestScore = score
                bestOption = option
                bestCount = 1
            } else if (score == bestScore && score > 0) {
                bestCount++
            }
        }
        return if (bestScore >= 60 && bestCount == 1) bestOption else null
    }

    private fun parseOrdinal(normalizedText: String): Int? {
        val text = normalizedText.replace(Regex("\\s+(را|رو)$"), "").trim()
        val single = mapOf("1" to 0, "2" to 1, "3" to 2, "4" to 3)
        single[text]?.let { return it }
        val ordinals = mapOf(
            "اول" to 0, "اولی" to 0, "اولین" to 0, "یک" to 0,
            "دوم" to 1, "دومی" to 1, "دومین" to 1, "دو" to 1,
            "سوم" to 2, "سومی" to 2, "سومین" to 2, "سه" to 2,
            "چهارم" to 3, "چهارمی" to 3, "چهارمین" to 3, "چهار" to 3
        )
        ordinals[text]?.let { return it }
        val prefixed = Regex("^(?:گزینه|شماره|مورد|انتخاب)\\s+(.+)$").find(text)
        if (prefixed != null) {
            val rest = prefixed.groupValues[1].trim()
            ordinals[rest]?.let { return it }
            single[rest]?.let { return it }
        }
        return null
    }

    private fun isCancelPhrase(normalizedText: String): Boolean {
        val exact = setOf(
            "لغو", "لغو کن", "بیخیال", "ولش کن", "نه", "خیر", "نخیر", "کنسل", "کنسل کن",
            "هیچکدام", "هیچ کدام", "منصرف شدم", "نمیخوام", "نمی خواهم", "پشیمون شدم"
        )
        return normalizedText in exact ||
            normalizedText.startsWith("لغو ") ||
            normalizedText.startsWith("بیخیال ") ||
            normalizedText.startsWith("کنسل ")
    }

    private fun isNoPhrase(normalizedText: String): Boolean {
        val exact = setOf(
            "نه", "خیر", "نخیر", "لغو", "لغو کن", "نفرست", "نفرستش", "ارسال نکن", "کنسل",
            "no", "cancel"
        )
        return normalizedText in exact ||
            normalizedText.startsWith("نه ") ||
            normalizedText.startsWith("خیر ") ||
            normalizedText.startsWith("لغو ") ||
            normalizedText.startsWith("نفرست") ||
            normalizedText.startsWith("ارسال نکن")
    }

    private fun isYesPhrase(normalizedText: String): Boolean {
        val text = normalizedText.removeSuffix(" رو").trim()
        val exact = setOf(
            "بله", "اره", "آره", "بلی", "اوکی", "باشه", "حتما", "تایید", "ارسال", "بفرست",
            "بفرستش", "yes", "ok", "confirm", "send"
        )
        return text in exact ||
            text.startsWith("بله ") ||
            text.startsWith("اره ") ||
            text.startsWith("آره ") ||
            text.startsWith("باشه ") ||
            text.startsWith("ارسال ") ||
            text.startsWith("بفرست ") ||
            text.startsWith("تایید ")
    }

    private suspend fun executeIntent(intent: CommandIntent) {
        when (intent) {
            is CommandIntent.Call -> handleCall(intent.query)
            is CommandIntent.Otp -> handleOtp(intent)
            is CommandIntent.ReadLastSms -> handleReadLastSms(intent)
            is CommandIntent.SendSms -> handleSendSms(intent.recipient, intent.message)
            CommandIntent.TimeNow -> {
                val now = PersianDateTime.now()
                respond(
                    text = localize(now.timeSpeech, now.timeSpeechEn),
                    speech = localize(now.timeSpeech, now.timeSpeechEn),
                    kind = "time"
                )
            }
            CommandIntent.DateNow -> {
                val now = PersianDateTime.now()
                respond(
                    text = localize(now.dateSpeech, now.dateSpeechEn),
                    speech = localize(now.dateSpeech, now.dateSpeechEn),
                    kind = "date"
                )
            }
            CommandIntent.BatteryStatus -> handleBattery()
            CommandIntent.PlayRandomMusic -> handlePlayMusic(random = true)
            CommandIntent.PlayLastMusic -> handlePlayMusic(random = false)
            CommandIntent.StopMusic -> handleStopMusic()
            is CommandIntent.OpenApp -> handleOpenApp(intent.query)
            CommandIntent.Help -> respond(text = HELP_TEXT, speech = HELP_SPEECH, kind = "help")
            CommandIntent.Stop -> {
                pendingAction = null
                musicHelper.stop()
                respond(
                    text = localize("باشد، هر وقت لازم داشتی «تینو» بگو.", "Okay, say “Tino” whenever you need me."),
                    speech = localize("باشد.", "Okay."),
                    kind = "ack",
                    followUp = false
                )
            }
            CommandIntent.Unknown -> respond(
                text = UNKNOWN_TEXT,
                speech = localize(
                    "متوجه نشدم. مثلا بگویید با محمد رضایی تماس بگیر، یا آخرین پیامک را بخوان.",
                    "I didn't understand. For example, say \"call Mohammad Rezaei\" or \"read my latest SMS\"."
                ),
                kind = "error",
                followUp = true
            )
        }
    }

    private suspend fun handleCall(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            respond(
                text = localize(
                    "نام مخاطب را متوجه نشدم. مثلاً بگویید «با محمد رضایی تماس بگیر».",
                    "I didn't get the contact name. For example, say \"call Mohammad Rezaei\"."
                ),
                speech = localize("نام مخاطب را متوجه نشدم.", "I didn't get the contact name."),
                kind = "error",
                followUp = true
            )
            return
        }
        if (!ContactResolver.isPhoneNumber(query) && !PermissionUtils.isGranted(appContext, TinoPermission.READ_CONTACTS)) {
            respondNeedPermission(localize("پیدا کردن مخاطب", "finding contacts"), TinoPermission.READ_CONTACTS)
            return
        }
        if (!PermissionUtils.isGranted(appContext, TinoPermission.CALL_PHONE)) {
            respondNeedPermission(localize("تماس تلفنی", "making phone calls"), TinoPermission.CALL_PHONE)
            return
        }

        when (val result = withContext(Dispatchers.IO) { contactResolver.lookup(query) }) {
            is ContactLookupResult.Found -> startCall(result.contact)
            is ContactLookupResult.Ambiguous -> {
                val options = newPendingOptions(result.options)
                pendingAction = PendingAction.CallChoice(options)
                val choices = options.mapIndexed { index, option ->
                    ChatChoice(option.id, choiceLabel(option.candidate), if (index == 0) "primary" else "secondary")
                }
                respond(
                    text = localize("چند مخاطب پیدا کردم. با کدام تماس بگیرم؟", "I found several contacts. Who should I call?"),
                    speech = localize("چند مخاطب پیدا کردم. کدام را می‌خواهید؟", "I found several contacts. Which one do you want?"),
                    kind = "choice",
                    choices = choices,
                    followUp = true
                )
            }
            is ContactLookupResult.NotFound -> {
                if (result.suggestions.isNotEmpty()) {
                    val options = newPendingOptions(result.suggestions)
                    pendingAction = PendingAction.CallChoice(options)
                    val choices = options.mapIndexed { index, option ->
                        ChatChoice(option.id, choiceLabel(option.candidate), if (index == 0) "primary" else "secondary")
                    }
                    respond(
                        text = localize(
                            "مخاطبی با نام «${result.query}» پیدا نکردم. شاید منظورتان یکی از این افراد بود؟",
                            "I couldn't find a contact named “${result.query}”. Did you mean one of these people?"
                        ),
                        speech = localize(
                            "مخاطبی با این نام پیدا نکردم. شاید منظورتان ${result.suggestions.first().name} بود؟",
                            "I couldn't find a contact with that name. Did you mean ${result.suggestions.first().name}?"
                        ),
                        kind = "error",
                        choices = choices,
                        followUp = true
                    )
                } else {
                    respond(
                        text = localize(
                            "مخاطبی با نام «${result.query}» در دفترچه تلفن پیدا نکردم.",
                            "I couldn't find a contact named “${result.query}” in your contacts."
                        ),
                        speech = localize("مخاطبی با این نام پیدا نکردم.", "I couldn't find a contact with that name."),
                        kind = "error",
                        followUp = true
                    )
                }
            }
            ContactLookupResult.NoPermission ->
                respondNeedPermission(localize("پیدا کردن مخاطب", "finding contacts"), TinoPermission.READ_CONTACTS)
        }
    }

    private fun startCall(contact: ContactCandidate) {
        val label = contact.name
        val number = contact.number
        val detail = if (label.startsWith("شماره ")) null else PersianText.toPersianDigits(number)
        respond(
            text = localize("در حال تماس با $label…", "Calling $label…"),
            speech = localize("در حال تماس با $label.", "Calling $label."),
            kind = "call",
            detail = detail,
            followUp = false,
            afterSpeech = {
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) { callHelper.placeCall(number, appVisible) }
                    when (outcome) {
                        CallOutcome.PLACED -> enterIdleOrStandby()
                        CallOutcome.DIALER_ONLY -> {
                            val notified = !appVisible &&
                                callNotificationHelper.showCallNotification(label, number)
                            if (notified) {
                                respond(
                                    text = localize(
                                        "شماره‌گیری مستقیم ممکن نشد. روی اعلان «تماس با $label» بزنید تا تماس برقرار شود.",
                                        "Direct dialing wasn't possible. Tap the “Call $label” notification to start the call."
                                    ),
                                    speech = localize(
                                        "شماره‌گیری مستقیم ممکن نشد. برای تماس روی اعلان بزنید.",
                                        "Direct dialing wasn't possible. Tap the notification to call."
                                    ),
                                    kind = "call",
                                    detail = detail,
                                    followUp = false
                                )
                            } else {
                                addMessage(
                                    ChatMessage(
                                        id = UUID.randomUUID().toString(),
                                        role = "assistant",
                                        text = localize(
                                            "شماره‌گیری مستقیم ممکن نشد؛ شماره در برنامه تماس باز شد. دکمه تماس را بزنید.",
                                            "Direct dialing wasn't possible; the number opened in the phone app. Tap the call button."
                                        ).resolved(),
                                        kind = "error"
                                    )
                                )
                                enterIdleOrStandby()
                            }
                        }
                        CallOutcome.FAILED -> {
                            val notified = callNotificationHelper.showCallNotification(label, number)
                            if (notified) {
                                respond(
                                    text = localize(
                                        "تماس مستقیم ممکن نشد. برای برقراری تماس روی اعلان «تماس با $label» بزنید.",
                                        "The call couldn't be placed directly. Tap the “Call $label” notification to connect the call."
                                    ),
                                    speech = localize(
                                        "تماس مستقیم ممکن نشد. برای تماس روی اعلان بزنید.",
                                        "The call couldn't be placed directly. Tap the notification to call."
                                    ),
                                    kind = "call",
                                    detail = detail,
                                    followUp = false
                                )
                            } else {
                                respond(
                                    text = localize(
                                        "تماس برقرار نشد. ممکن است امکان تماس تلفنی روی این دستگاه فعال نباشد یا دسترسی اعلان‌ها داده نشده باشد.",
                                        "The call could not be connected. Phone calling may be unavailable on this device or notification access may not be granted."
                                    ),
                                    speech = localize("تماس برقرار نشد.", "The call could not be connected."),
                                    kind = "error",
                                    followUp = true
                                )
                            }
                        }
                    }
                }
            }
        )
    }

    private suspend fun handleReadLastSms(intent: CommandIntent.ReadLastSms) {
        if (!PermissionUtils.isGranted(appContext, TinoPermission.READ_SMS)) {
            respondNeedPermission(localize("خواندن پیامک", "reading SMS"), TinoPermission.READ_SMS)
            return
        }
        val item = withContext(Dispatchers.IO) { smsHelper.latestInbox() }
        if (item == null) {
            respond(
                text = localize("هیچ پیامک دریافتی پیدا نکردم.", "I couldn't find any received SMS."),
                speech = localize("هیچ پیامک دریافتی پیدا نکردم.", "I couldn't find any received SMS."),
                kind = "error",
                followUp = true
            )
            return
        }
        val senderName = resolveSender(item.sender)
        val body = item.body.trim()
        if (body.isEmpty()) {
            respond(
                text = localize("آخرین پیامک دریافتی از $senderName خالی است.", "Your latest received SMS from $senderName is empty."),
                speech = localize("آخرین پیامک دریافتی خالی است.", "The latest received SMS is empty."),
                kind = "error",
                sender = senderName,
                followUp = true
            )
            return
        }
        val persian = PersianText.hasPersian(body)
        val speechLang = if (persian && persianTtsAvailable) SpeechLang.PERSIAN else SpeechLang.ENGLISH

        when {
            intent.read && intent.copy -> {
                val copied = copyToClipboard(body)
                val speech = if (persian) {
                    localize(
                        fa = "آخرین پیامک دریافتی از $senderName است. $body. " +
                            if (copied) "متن پیام را هم کپی کردم." else "کپی متن پیام انجام نشد.",
                        en = "Your latest received SMS is from $senderName. $body. " +
                            if (copied) "I also copied the message text." else "Copying the message text failed."
                    )
                } else {
                    localize(body, body)
                }
                respond(
                    text = localize(
                        fa = if (copied) {
                            "آخرین پیامک دریافتی از $senderName (متن پیام کپی شد):"
                        } else {
                            "آخرین پیامک دریافتی از $senderName (کپی متن ممکن نشد):"
                        },
                        en = if (copied) {
                            "Your latest received SMS from $senderName (message copied):"
                        } else {
                            "Your latest received SMS from $senderName (copy failed):"
                        }
                    ),
                    speech = speech,
                    speechLang = speechLang,
                    kind = "sms",
                    detail = body,
                    sender = senderName,
                    followUp = true
                )
            }
            intent.copy -> {
                val copied = copyToClipboard(body)
                respond(
                    text = localize(
                        fa = if (copied) {
                            "متن آخرین پیامک دریافتی از $senderName کپی شد."
                        } else {
                            "کپی متن آخرین پیامک ممکن نشد."
                        },
                        en = if (copied) {
                            "The latest received SMS from $senderName was copied."
                        } else {
                            "Could not copy the latest SMS text."
                        }
                    ),
                    speech = localize(
                        fa = if (copied) "متن آخرین پیامک از $senderName کپی شد." else "کپی متن پیام انجام نشد.",
                        en = if (copied) "The latest SMS from $senderName was copied." else "Copying the message failed."
                    ),
                    kind = "sms",
                    detail = body,
                    sender = senderName,
                    followUp = true
                )
            }
            else -> {
                respond(
                    text = localize(
                        fa = "آخرین پیامک دریافتی از $senderName:",
                        en = "Your latest received SMS from $senderName:"
                    ),
                    speech = if (persian) {
                        localize(
                            fa = "آخرین پیامک دریافتی از $senderName است. $body",
                            en = "Your latest received SMS is from $senderName. $body"
                        )
                    } else {
                        localize(body, body)
                    },
                    speechLang = speechLang,
                    kind = "sms",
                    detail = body,
                    sender = senderName,
                    followUp = true
                )
            }
        }
    }

    private suspend fun handleOtp(intent: CommandIntent.Otp) {
        if (!PermissionUtils.isGranted(appContext, TinoPermission.READ_SMS)) {
            respondNeedPermission(localize("خواندن پیامک", "reading SMS"), TinoPermission.READ_SMS)
            return
        }
        val item = withContext(Dispatchers.IO) { smsHelper.latestInbox() }
        if (item == null) {
            respond(
                text = localize(
                    "هیچ پیامک دریافتی برای پیدا کردن کد تأیید وجود ندارد.",
                    "There is no received SMS to find a verification code in."
                ),
                speech = localize("هیچ پیامک دریافتی پیدا نکردم.", "I couldn't find any received SMS."),
                kind = "error",
                followUp = true
            )
            return
        }
        val senderName = resolveSender(item.sender)
        val code = OtpExtractor.extract(item.body)
        if (code == null) {
            respond(
                text = localize(
                    "در آخرین پیامک دریافتی از $senderName کد تأییدی پیدا نکردم.",
                    "I couldn't find a verification code in the latest SMS from $senderName."
                ),
                speech = localize(
                    "در آخرین پیامک دریافتی کد تأییدی پیدا نکردم.",
                    "I couldn't find a verification code in the latest received SMS."
                ),
                kind = "error",
                detail = item.body.trim().ifEmpty { null },
                sender = senderName,
                followUp = true
            )
            return
        }

        val copied = if (intent.copy) copyToClipboard(code) else false
        val read = intent.read
        val text = localize(
            fa = when {
                intent.copy && copied && read -> "کد تأیید در آخرین پیامک از $senderName پیدا شد، خوانده شد و کپی شد."
                intent.copy && copied -> "کد تأیید در آخرین پیامک از $senderName پیدا شد و کپی شد."
                intent.copy -> "کد تأیید پیدا شد؛ اما کپی آن انجام نشد."
                else -> "کد تأیید در آخرین پیامک از $senderName پیدا شد."
            },
            en = when {
                intent.copy && copied && read -> "The verification code in the latest SMS from $senderName was found, read and copied."
                intent.copy && copied -> "The verification code in the latest SMS from $senderName was found and copied."
                intent.copy -> "The verification code was found, but copying it failed."
                else -> "The verification code in the latest SMS from $senderName was found."
            }
        )
        val speech = localize(
            fa = buildString {
                if (read) append("کد تأیید شما، ${PersianText.spellDigits(code)} است. ")
                if (intent.copy) append(if (copied) "کد را کپی کردم." else "کپی کد انجام نشد.")
                if (isEmpty()) append("کد تأیید پیدا شد.")
            }.trim(),
            en = buildString {
                if (read) append("Your verification code is $code. ")
                if (intent.copy) append(if (copied) "I copied the code." else "Copying the code failed.")
                if (isEmpty()) append("The verification code was found.")
            }.trim()
        )

        respond(
            text = text,
            speech = speech,
            kind = "otp",
            detail = item.body.trim().ifEmpty { null },
            sender = senderName,
            code = code,
            followUp = true
        )
    }

    private suspend fun handleSendSms(rawRecipient: String, message: String) {
        if (!PermissionUtils.isGranted(appContext, TinoPermission.SEND_SMS)) {
            respondNeedPermission(localize("ارسال پیامک", "sending SMS"), TinoPermission.SEND_SMS)
            return
        }
        val query = rawRecipient.trim()
        if (query.isBlank()) {
            respond(
                text = localize(
                    "مخاطب پیام را متوجه نشدم. مثلاً بگویید «به محمد رضایی پیامک بده که فردا می‌آیم».",
                    "I didn't get the message recipient. For example, say \"send a SMS to Mohammad Rezaei that I'll be there tomorrow\"."
                ),
                speech = localize("مخاطب پیام را متوجه نشدم.", "I didn't get the message recipient."),
                kind = "error",
                followUp = true
            )
            return
        }
        if (!ContactResolver.isPhoneNumber(query) && !PermissionUtils.isGranted(appContext, TinoPermission.READ_CONTACTS)) {
            respondNeedPermission(localize("پیدا کردن مخاطب", "finding contacts"), TinoPermission.READ_CONTACTS)
            return
        }

        when (val result = withContext(Dispatchers.IO) { contactResolver.lookup(query) }) {
            is ContactLookupResult.Found -> {
                if (message.isBlank()) {
                    pendingAction = PendingAction.AskSmsText(result.contact)
                    respond(
                        text = localize(
                            "متن پیام برای ${result.contact.name} چیست؟ بگویید یا بنویسید.",
                            "What should the message to ${result.contact.name} say? Say or type it."
                        ),
                        speech = localize(
                            "چه پیامی برای ${result.contact.name} بنویسم؟",
                            "What message should I write to ${result.contact.name}?"
                        ),
                        kind = "text",
                        followUp = true
                    )
                } else {
                    askSmsConfirm(newConfirm(result.contact, message))
                }
            }
            is ContactLookupResult.Ambiguous -> {
                val options = newPendingOptions(result.options)
                pendingAction = PendingAction.SmsChoice(options, message)
                val choices = options.mapIndexed { index, option ->
                    ChatChoice(option.id, choiceLabel(option.candidate), if (index == 0) "primary" else "secondary")
                }
                respond(
                    text = localize(
                        "چند مخاطب پیدا کردم. پیام برای کدام ارسال شود؟",
                        "I found several contacts. Who should the message go to?"
                    ),
                    speech = localize(
                        "چند مخاطب پیدا کردم. پیام برای کدام ارسال شود؟",
                        "I found several contacts. Who should the message go to?"
                    ),
                    kind = "choice",
                    choices = choices,
                    followUp = true
                )
            }
            is ContactLookupResult.NotFound -> respond(
                text = localize(
                    "مخاطبی با نام «${result.query}» پیدا نکردم؛ پیام ارسال نشد.",
                    "I couldn't find a contact named “${result.query}”; the message was not sent."
                ),
                speech = localize(
                    "مخاطبی با این نام پیدا نکردم. پیام ارسال نشد.",
                    "I couldn't find a contact with that name. The message was not sent."
                ),
                kind = "error",
                followUp = true
            )
            ContactLookupResult.NoPermission ->
                respondNeedPermission(localize("پیدا کردن مخاطب", "finding contacts"), TinoPermission.READ_CONTACTS)
        }
    }

    private fun newConfirm(contact: ContactCandidate, text: String): PendingAction.ConfirmSms {
        val confirm = PendingAction.ConfirmSms(
            contact = contact,
            text = text,
            confirmId = "confirm_${UUID.randomUUID()}",
            cancelId = "cancel_${UUID.randomUUID()}"
        )
        pendingAction = confirm
        return confirm
    }

    private fun askSmsConfirm(confirm: PendingAction.ConfirmSms) {
        pendingAction = confirm
        val label = confirm.contact.name
        val choices = listOf(
            ChatChoice(confirm.confirmId, localize("بله، ارسال کن", "Yes, send").resolved(), "primary"),
            ChatChoice(confirm.cancelId, localize("لغو", "Cancel").resolved(), "danger")
        )
        respond(
            text = localize("این پیام برای $label ارسال شود؟", "Should this message be sent to $label?"),
            speech = localize(
                fa = "برای $label این پیام را می‌فرستم: ${confirm.text}. اگر درست است بگویید بله.",
                en = "I'm about to send this message to $label: ${confirm.text}. If it's correct, say yes."
            ),
            kind = "confirm",
            detail = confirm.text,
            choices = choices,
            followUp = true
        )
    }

    private suspend fun sendSmsAndRespond(contact: ContactCandidate, text: String) {
        if (!PermissionUtils.isGranted(appContext, TinoPermission.SEND_SMS)) {
            respondNeedPermission(localize("ارسال پیامک", "sending SMS"), TinoPermission.SEND_SMS)
            return
        }
        when (val result = withContext(Dispatchers.IO) { smsHelper.sendSms(contact.number, text) }) {
            SmsSendResult.Sent -> respond(
                text = localize("پیام برای ${contact.name} ارسال شد.", "The message to ${contact.name} was sent."),
                speech = localize("پیام برای ${contact.name} ارسال شد.", "The message to ${contact.name} was sent."),
                kind = "smsSent",
                detail = text,
                followUp = true
            )
            SmsSendResult.NoRadio -> respond(
                text = localize(
                    "این دستگاه امکان ارسال پیامک ندارد؛ پیام ارسال نشد.",
                    "This device can't send SMS; the message was not sent."
                ),
                speech = localize(
                    "این دستگاه امکان ارسال پیامک ندارد. پیام ارسال نشد.",
                    "This device can't send SMS. The message was not sent."
                ),
                kind = "error",
                detail = text,
                followUp = true
            )
            is SmsSendResult.Failed -> {
                val textResult: LocalizedText
                val speechResult: LocalizedText
                when (result.errorCode) {
                    SmsManager.RESULT_ERROR_RADIO_OFF -> {
                        textResult = localize(
                            "ارسال پیام برای ${contact.name} ناموفق بود؛ آنتن گوشی یا حالت هواپیما را بررسی کنید.",
                            "Sending the message to ${contact.name} failed; check the phone signal or airplane mode."
                        )
                        speechResult = localize(
                            "ارسال پیام ناموفق بود. آنتن گوشی خاموش است.",
                            "Sending the message failed. The phone has no signal."
                        )
                    }
                    SmsManager.RESULT_ERROR_NO_SERVICE -> {
                        textResult = localize(
                            "ارسال پیام برای ${contact.name} ناموفق بود؛ سرویس پیامک در دسترس نیست.",
                            "Sending the message to ${contact.name} failed; the SMS service is unavailable."
                        )
                        speechResult = localize(
                            "ارسال پیام ناموفق بود. سرویس پیامک در دسترس نیست.",
                            "Sending the message failed. The SMS service is unavailable."
                        )
                    }
                    SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> {
                        textResult = localize(
                            "ارسال پیام برای ${contact.name} ناموفق بود؛ تعداد پیام‌های ارسالی بیش از حد مجاز است.",
                            "Sending the message to ${contact.name} failed; the allowed number of messages was exceeded."
                        )
                        speechResult = localize(
                            "ارسال پیام ناموفق بود. تعداد پیام‌های ارسالی بیش از حد مجاز است.",
                            "Sending the message failed. The allowed number of messages was exceeded."
                        )
                    }
                    else -> {
                        textResult = localize(
                            "ارسال پیام برای ${contact.name} ناموفق بود. ممکن است سرویس پیامک یا سیم‌کارت در دسترس نباشد.",
                            "Sending the message to ${contact.name} failed. The SMS service or SIM card may be unavailable."
                        )
                        speechResult = localize("ارسال پیام ناموفق بود.", "Sending the message failed.")
                    }
                }
                respond(
                    text = textResult,
                    speech = speechResult,
                    kind = "error",
                    detail = text,
                    followUp = true
                )
            }
        }
    }

    private fun handleBattery() {
        val batteryManager = appContext.getSystemService(BatteryManager::class.java)
        var percent = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (percent !in 0..100) {
            val intent = runCatching {
                appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) percent = level * 100 / scale
        }
        if (percent !in 0..100) {
            respond(
                text = localize(
                    "در حال حاضر نمی‌توانم میزان شارژ باتری را بخوانم.",
                    "I can't read the battery level right now."
                ),
                speech = localize(
                    "در حال حاضر نمی‌توانم میزان شارژ باتری را بخوانم.",
                    "I can't read the battery level right now."
                ),
                kind = "error",
                followUp = true
            )
            return
        }
        val charging = runCatching { batteryManager?.isCharging == true }.getOrDefault(false)
        val percentText = PersianText.toPersianDigits(percent.toString())
        respond(
            text = localize(
                fa = "شارژ باتری $percentText درصد است" + if (charging) " و گوشی در حال شارژ است." else ".",
                en = "The battery level is $percent percent" + if (charging) " and the phone is charging." else "."
            ),
            speech = localize(
                fa = "شارژ باتری $percentText درصد است" + if (charging) " و گوشی در حال شارژ است." else ".",
                en = "The battery level is $percent percent" + if (charging) " and the phone is charging." else "."
            ),
            kind = "battery",
            followUp = true
        )
    }

    private suspend fun handlePlayMusic(random: Boolean) {
        if (!PermissionUtils.isGranted(appContext, TinoPermission.READ_MEDIA_AUDIO)) {
            respondNeedPermission(localize("پخش آهنگ", "playing music"), TinoPermission.READ_MEDIA_AUDIO)
            return
        }
        val track: AudioTrack? = withContext(Dispatchers.IO) {
            if (random) musicHelper.pickRandom() else musicHelper.pickLast()
        }
        if (track == null) {
            respond(
                text = localize(
                    "هیچ آهنگی در گوشی پیدا نکردم. مطمئن شوید فایل‌های صوتی روی گوشی ذخیره شده‌اند.",
                    "I couldn't find any songs on the phone. Make sure audio files are stored on the device."
                ),
                speech = localize("هیچ آهنگی در گوشی پیدا نکردم.", "I couldn't find any songs on the phone."),
                kind = "error",
                followUp = true
            )
            return
        }
        val title = track.title
        val artistPart = if (track.artist.isNotBlank()) " از ${track.artist}" else ""
        val artistPartEn = if (track.artist.isNotBlank()) " by ${track.artist}" else ""
        val speech = localize(
            fa = if (random) {
                "آهنگ تصادفی «$title»$artistPart را پخش می‌کنم."
            } else {
                "آخرین آهنگ «$title»$artistPart را پخش می‌کنم."
            },
            en = if (random) {
                "Playing a random song: $title$artistPartEn."
            } else {
                "Playing the last song: $title$artistPartEn."
            }
        )
        respond(
            text = localize(
                fa = if (random) "پخش آهنگ تصادفی: «$title»$artistPart" else "پخش آخرین آهنگ: «$title»$artistPart",
                en = if (random) "Playing a random song: $title$artistPartEn" else "Playing the last song: $title$artistPartEn"
            ),
            speech = speech,
            kind = "music",
            detail = if (track.artist.isNotBlank()) "$title — ${track.artist}" else title,
            followUp = false,
            afterSpeech = {
                scope.launch {
                    val error = withContext(Dispatchers.IO) { musicHelper.play(track) }
                    if (error != null) {
                        addMessage(
                            ChatMessage(
                                id = UUID.randomUUID().toString(),
                                role = "assistant",
                                text = error,
                                kind = "error"
                            )
                        )
                    }
                    enterIdleOrStandby()
                }
            }
        )
    }

    private fun handleStopMusic() {
        val wasPlaying = musicHelper.stop()
        respond(
            text = localize(
                fa = if (wasPlaying) "پخش آهنگ متوقف شد." else "در حال حاضر آهنگی در حال پخش نیست.",
                en = if (wasPlaying) "Music playback stopped." else "No music is playing right now."
            ),
            speech = localize(
                fa = if (wasPlaying) "پخش آهنگ متوقف شد." else "آهنگی در حال پخش نیست.",
                en = if (wasPlaying) "Music playback stopped." else "No music is playing."
            ),
            kind = "ack",
            followUp = true
        )
    }

    private suspend fun handleOpenApp(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isBlank()) {
            respond(
                text = localize(
                    "نام برنامه را متوجه نشدم. مثلاً بگویید «تلگرام را باز کن».",
                    "I didn't get the app name. For example, say \"open Telegram\"."
                ),
                speech = localize("نام برنامه را متوجه نشدم.", "I didn't get the app name."),
                kind = "error",
                followUp = true
            )
            return
        }
        val result = withContext(Dispatchers.IO) { appLauncher.open(query) }
        if (result.opened) {
            respond(
                text = localize("برنامه «${result.label}» باز شد.", "The app “${result.label}” was opened."),
                speech = localize("برنامه ${result.label} باز شد.", "The app ${result.label} was opened."),
                kind = "ack",
                followUp = false
            )
        } else {
            respond(
                text = localize(
                    "برنامه‌ای با نام «$query» روی گوشی پیدا نکردم.",
                    "I couldn't find an app named “$query” on the phone."
                ),
                speech = localize("برنامه‌ای با این نام پیدا نکردم.", "I couldn't find an app with that name."),
                kind = "error",
                followUp = true
            )
        }
    }

    private suspend fun resolveSender(rawSender: String): String {
        val sender = rawSender.trim()
        if (sender.isEmpty()) return "ناشناس"
        if (PermissionUtils.isGranted(appContext, TinoPermission.READ_CONTACTS)) {
            val name = withContext(Dispatchers.IO) { contactResolver.lookupNameForNumber(sender) }
            if (!name.isNullOrBlank()) return name
        }
        return PersianText.toPersianDigits(sender)
    }

    private fun copyToClipboard(text: String): Boolean {
        return runCatching {
            val clipboard = appContext.getSystemService(ClipboardManager::class.java) ?: return@runCatching false
            clipboard.setPrimaryClip(ClipData.newPlainText("کد یا متن تینو", text))
            true
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------------
    // Response helpers
    // ---------------------------------------------------------------------

    private fun respond(
        text: LocalizedText,
        speech: LocalizedText = text,
        kind: String = "text",
        detail: String? = null,
        sender: String? = null,
        code: String? = null,
        choices: List<ChatChoice> = emptyList(),
        speechLang: SpeechLang = SpeechLang.AUTO,
        followUp: Boolean = true,
        forceSpeak: Boolean = false,
        afterSpeech: (() -> Unit)? = null
    ) {
        addMessage(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                role = "assistant",
                text = text.resolved(),
                kind = kind,
                detail = detail,
                sender = sender,
                code = code,
                choices = choices
            )
        )
        speakAndThen(speech.resolved(), speechLang, forceSpeak) {
            if (afterSpeech != null) afterSpeech() else finishTurn(followUp)
        }
    }

    private fun promptOnly(speech: LocalizedText, followUp: Boolean = true) {
        _state.update {
            it.copy(status = AssistantStatus.PROCESSING, message = EngineMessages.THINKING.resolved(), partial = "", amplitude = 0f)
        }
        speakAndThen(speech.resolved(), SpeechLang.AUTO) {
            finishTurn(followUp)
        }
    }

    private fun respondNeedPermission(feature: LocalizedText, permission: TinoPermission) {
        respond(
            text = localize(
                "برای ${feature.fa} به دسترسی «${permission.title}» نیاز دارم. آن را از بخش «مدیریت دسترسی‌ها» فعال کنید.",
                "I need the “${permission.titleEn}” permission to ${feature.en}. You can enable it in App permissions."
            ),
            speech = localize(
                "برای این کار، دسترسی ${permission.title} را به تینو بدهید.",
                "To do this, please grant Tino the ${permission.titleEn} permission."
            ),
            kind = "permission",
            followUp = false
        )
    }

    private fun finishTurn(followUpAllowed: Boolean) {
        if (widgetSession) {
            enterIdleOrStandby()
            return
        }
        val canListenNow = serviceActive || appVisible
        if (followUpAllowed && canListenNow && (settings.conversationMode || pendingAction != null)) {
            if (!PermissionUtils.isGranted(appContext, TinoPermission.RECORD_AUDIO)) {
                enterIdleOrStandby()
                return
            }
            beginListening(ListenPurpose.COMMAND, isFollowUp = true)
        } else {
            enterIdleOrStandby()
        }
    }

    private fun enterIdleOrStandby() {
        isFollowUp = false
        purpose = ListenPurpose.NONE
        cancelScheduledListening()
        cancelRecognizer()
        sessionSource = SessionSource.NONE
        val stopServiceForWidget = widgetSession && serviceActive && !settings.wakeWordEnabled
        widgetSession = false
        if (stopServiceForWidget) {
            _state.update {
                it.copy(
                    status = AssistantStatus.IDLE,
                    message = EngineMessages.IDLE.resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
            WakeWordService.stop(appContext)
            return
        }
        if (serviceActive) {
            _state.update {
                it.copy(
                    status = AssistantStatus.STANDBY,
                    message = EngineMessages.STANDBY.resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
            scheduleStandbyListening(250)
        } else {
            _state.update {
                it.copy(
                    status = AssistantStatus.IDLE,
                    message = EngineMessages.IDLE.resolved(),
                    partial = "",
                    amplitude = 0f
                )
            }
        }
    }

    private fun addMessage(message: ChatMessage) {
        scope.launch { historyRepository.add(message) }
    }

    private fun newPendingOptions(candidates: List<ContactCandidate>): List<PendingOption> {
        return candidates.map { PendingOption("choice_${UUID.randomUUID()}", it) }
    }

    private fun choiceLabel(candidate: ContactCandidate): String {
        return if (candidate.name.startsWith("شماره ")) {
            candidate.name
        } else {
            "${candidate.name} — ${PersianText.toPersianDigits(candidate.number)}"
        }
    }

    companion object {
        private val HELP_TEXT = LocalizedText(
            fa = """
                من می‌توانم این کارها را انجام دهم:
                • تماس: «با محمد رضایی تماس بگیر»
                • خواندن پیامک: «آخرین پیامک دریافتی را بخوان»
                • کد تأیید: «کد تأیید در آخرین پیامک را بخوان و کپی کن»
                • ارسال پیامک: «به محمد رضایی پیامک بده که فردا می‌آیم»
                • ساعت و تاریخ: «ساعت چند است؟» یا «امروز چند شنبه است؟»
                • شارژ باتری: «شارژ باتری چقدر است؟»
                • باز کردن برنامه: «تلگرام را باز کن»
                • پخش آهنگ: «یک آهنگ پخش کن» یا «آخرین آهنگ را پخش کن»
            """.trimIndent(),
            en = """
                I can do these things:
                • Calls: say \"call Mohammad Rezaei\"
                • Read SMS: say \"read my latest received SMS\"
                • Verification code: say \"read and copy the verification code from the latest SMS\"
                • Send SMS: say \"send a SMS to Mohammad Rezaei that I'll be there tomorrow\"
                • Time and date: say \"what time is it?\" or \"what day is today?\"
                • Battery: say \"how is the battery charge?\"
                • Open apps: say \"open Telegram\"
                • Music: say \"play a song\" or \"play the last song\"
            """.trimIndent()
        )

        private val HELP_SPEECH = LocalizedText(
            fa = "می‌توانم با مخاطبین تماس بگیرم، آخرین پیامک را بخوانم، کد تأیید را پیدا و کپی کنم، " +
                "پیامک بفرستم، ساعت، تاریخ و شارژ باتری را بگویم، آهنگ پخش کنم و برنامه‌ها را باز کنم.",
            en = "I can call your contacts, read your latest SMS, find and copy verification codes, " +
                "send messages, tell the time, date and battery level, play music and open apps."
        )

        private val UNKNOWN_TEXT = LocalizedText(
            fa = "متوجه نشدم. مثلاً بگویید «با محمد رضایی تماس بگیر»، «آخرین پیامک را بخوان»، «یک آهنگ پخش کن» یا «تلگرام را باز کن».",
            en = "I didn't understand. For example, say \"call Mohammad Rezaei\", \"read my latest SMS\", \"play a song\" or \"open Telegram\"."
        )
    }
}
