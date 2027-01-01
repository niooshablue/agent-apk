package ir.tino.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.tinoSettingsStore: DataStore<Preferences> by preferencesDataStore(name = "tino_settings")

class SettingsRepository(context: Context) {

    private val store = context.applicationContext.tinoSettingsStore

    val settings: Flow<AssistantSettings> = store.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            AssistantSettings(
                wakeWordEnabled = prefs[Keys.WAKE_WORD] ?: false,
                speakReplies = prefs[Keys.SPEAK_REPLIES] ?: true,
                conversationMode = prefs[Keys.CONVERSATION_MODE] ?: true,
                speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
                themeMode = prefs[Keys.THEME_MODE] ?: "system",
                ttsLanguage = prefs[Keys.TTS_LANGUAGE] ?: "auto",
                onboardingDone = prefs[Keys.ONBOARDING_DONE] ?: false
            )
        }

    suspend fun setWakeWordEnabled(value: Boolean) {
        store.edit { it[Keys.WAKE_WORD] = value }
    }

    suspend fun setSpeakReplies(value: Boolean) {
        store.edit { it[Keys.SPEAK_REPLIES] = value }
    }

    suspend fun setConversationMode(value: Boolean) {
        store.edit { it[Keys.CONVERSATION_MODE] = value }
    }

    suspend fun setSpeechRate(value: Float) {
        store.edit { it[Keys.SPEECH_RATE] = value.coerceIn(0.6f, 1.6f) }
    }

    suspend fun setThemeMode(value: String) {
        store.edit { it[Keys.THEME_MODE] = value }
    }

    suspend fun setTtsLanguage(value: String) {
        store.edit { it[Keys.TTS_LANGUAGE] = value }
    }

    suspend fun setOnboardingDone(value: Boolean) {
        store.edit { it[Keys.ONBOARDING_DONE] = value }
    }

    private object Keys {
        val WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
        val SPEAK_REPLIES = booleanPreferencesKey("speak_replies")
        val CONVERSATION_MODE = booleanPreferencesKey("conversation_mode")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val TTS_LANGUAGE = stringPreferencesKey("tts_language")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }
}
