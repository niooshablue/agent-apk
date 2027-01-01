package ir.tino.assistant.util

object PersianText {

    private val PERSIAN_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
    private val ARABIC_DIGITS = "٠١٢٣٤٥٦٧٨٩"
    private val DIACRITICS = Regex("[\\u064B-\\u065F\\u0670\\u0640]")
    private val PUNCTUATION = Regex("[\\p{Punct}«»؛،؟…\\u060C\\u061B\\u061F\\u066B\\u066C\\u066D\\u06D4\\u00AB\\u00BB]+")
    private val WHITESPACE = Regex("\\s+")
    private val WAKE_LATIN = Regex("(^|\\s)tino(\\s|$)")

    private val DIGIT_WORDS = arrayOf("صفر", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")

    fun toEnglishDigits(input: String): String = buildString(input.length) {
        for (ch in input) {
            val persianIndex = PERSIAN_DIGITS.indexOf(ch)
            val arabicIndex = ARABIC_DIGITS.indexOf(ch)
            when {
                persianIndex >= 0 -> append(('0' + persianIndex))
                arabicIndex >= 0 -> append(('0' + arabicIndex))
                else -> append(ch)
            }
        }
    }

    fun toPersianDigits(input: String): String = buildString(input.length) {
        for (ch in input) {
            if (ch in '0'..'9') append('۰' + (ch - '0')) else append(ch)
        }
    }

    /**
     * Normalizes Persian/Arabic text for natural-language matching.
     * Digits become ASCII, Arabic letter variants become Persian, and punctuation is removed.
     */
    fun normalize(input: String): String {
        var s = toEnglishDigits(input.trim().lowercase())
        s = s.replace('ي', 'ی')
            .replace('ى', 'ی')
            .replace('ئ', 'ی')
            .replace('ك', 'ک')
            .replace('ة', 'ه')
            .replace('ۀ', 'ه')
            .replace('ؤ', 'و')
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('ٱ', 'ا')
        s = s.replace("\u200c", " ")
            .replace("\u200d", "")
            .replace("\u200e", "")
            .replace("\u200f", "")
            .replace("\u202a", "")
            .replace("\u202b", "")
            .replace("\u202c", "")
        s = DIACRITICS.replace(s, "")
        s = PUNCTUATION.replace(s, " ")
        return WHITESPACE.replace(s, " ").trim()
    }

    fun normalizeCompact(input: String): String = normalize(input).replace(" ", "")

    fun hasPersian(text: String): Boolean = text.any { ch ->
        val code = ch.code
        code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF
    }

    fun digitsOnly(text: String): String = toEnglishDigits(text).filter { it in '0'..'9' }

    fun spellDigits(code: String): String {
        val digits = digitsOnly(code)
        if (digits.isEmpty()) return code
        return digits.map { DIGIT_WORDS[it - '0'] }.joinToString("، ")
    }

    fun containsWakeWord(text: String): Boolean {
        val n = normalize(text)
        if (n.isBlank()) return false
        return n.contains("تینو") || n.contains("تی نو") || WAKE_LATIN.containsMatchIn(n)
    }

    /** Removes polite greetings and the wake word from the start of a command. */
    fun stripWakePrefix(normalized: String): String {
        var s = normalized.trim()
        s = s.replace(Regex("^سلام(\\s+|$)"), "")
        s = s.replace(Regex("^(?:ای\\s+)?تینو(?:\\s+جان)?(?:\\s+|$)"), "")
        return s.trim()
    }
}
