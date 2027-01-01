package ir.tino.assistant.data

data class ChatChoice(
    val id: String,
    val label: String,
    val style: String = "secondary"
)

data class ChatMessage(
    val id: String,
    val role: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val kind: String = "text",
    val detail: String? = null,
    val sender: String? = null,
    val code: String? = null,
    val choices: List<ChatChoice> = emptyList()
) {
    val isUser: Boolean get() = role == "user"
}

data class LocalizedText(
    val fa: String,
    val en: String
)

data class AssistantSettings(
    val wakeWordEnabled: Boolean = false,
    val speakReplies: Boolean = true,
    val conversationMode: Boolean = true,
    val speechRate: Float = 1.0f,
    val themeMode: String = "system",
    val ttsLanguage: String = "auto",
    val onboardingDone: Boolean = false
)
