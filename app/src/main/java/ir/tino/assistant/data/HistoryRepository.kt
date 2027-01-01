package ir.tino.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.tinoHistoryStore: DataStore<Preferences> by preferencesDataStore(name = "tino_history")

class HistoryRepository(context: Context) {

    private val store = context.applicationContext.tinoHistoryStore

    val history: Flow<List<ChatMessage>> = store.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> decode(prefs[Keys.HISTORY]) }

    suspend fun add(message: ChatMessage) {
        store.edit { prefs ->
            val current = decode(prefs[Keys.HISTORY])
            val updated = (current + message).takeLast(MAX_MESSAGES)
            prefs[Keys.HISTORY] = encode(updated)
        }
    }

    suspend fun clear() {
        store.edit { it.remove(Keys.HISTORY) }
    }

    private object Keys {
        val HISTORY = stringPreferencesKey("messages_json")
    }

    companion object {
        private const val MAX_MESSAGES = 80

        fun encode(messages: List<ChatMessage>): String {
            val array = JSONArray()
            messages.forEach { message ->
                val obj = JSONObject()
                obj.put("id", message.id)
                obj.put("role", message.role)
                obj.put("text", message.text)
                obj.put("timestamp", message.timestamp)
                obj.put("kind", message.kind)
                obj.put("detail", message.detail ?: JSONObject.NULL)
                obj.put("sender", message.sender ?: JSONObject.NULL)
                obj.put("code", message.code ?: JSONObject.NULL)
                val choices = JSONArray()
                message.choices.forEach { choice ->
                    choices.put(
                        JSONObject()
                            .put("id", choice.id)
                            .put("label", choice.label)
                            .put("style", choice.style)
                    )
                }
                obj.put("choices", choices)
                array.put(obj)
            }
            return array.toString()
        }

        fun decode(json: String?): List<ChatMessage> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(json)
                val result = ArrayList<ChatMessage>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val choicesArray = obj.optJSONArray("choices") ?: JSONArray()
                    val choices = ArrayList<ChatChoice>(choicesArray.length())
                    for (j in 0 until choicesArray.length()) {
                        val choice = choicesArray.optJSONObject(j) ?: continue
                        choices.add(
                            ChatChoice(
                                id = choice.optString("id"),
                                label = choice.optString("label"),
                                style = choice.optString("style", "secondary")
                            )
                        )
                    }
                    result.add(
                        ChatMessage(
                            id = obj.optString("id"),
                            role = obj.optString("role", "assistant"),
                            text = obj.optString("text"),
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                            kind = obj.optString("kind", "text"),
                            detail = obj.optNullableString("detail"),
                            sender = obj.optNullableString("sender"),
                            code = obj.optNullableString("code"),
                            choices = choices
                        )
                    )
                }
                result
            }.getOrDefault(emptyList())
        }

        private fun JSONObject.optNullableString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            return optString(key)
        }
    }
}
