package ir.tino.assistant.nlu

import ir.tino.assistant.util.PersianText

object OtpExtractor {

    private val KEYWORD_BEFORE_NUMBER = Regex("(?:کد|رمز|otp|code|passcode|pin)[^0-9]{0,30}?(\\d{4,8})(?!\\d)")
    private val NUMBER_BEFORE_KEYWORD = Regex("(?<!\\d)(\\d{4,8})(?!\\d)[^0-9]{0,20}?(?:کد|رمز|otp|code|passcode)")
    private val ANY_NUMBER = Regex("(?<!\\d)(\\d{4,8})(?!\\d)")

    /**
     * Finds the most likely verification code in an SMS body.
     * Persian and Arabic digits are supported.
     */
    fun extract(raw: String): String? {
        val normalized = PersianText.normalize(raw)
        if (normalized.isEmpty()) return null

        KEYWORD_BEFORE_NUMBER.find(normalized)?.let { return it.groupValues[1] }
        NUMBER_BEFORE_KEYWORD.find(normalized)?.let { return it.groupValues[1] }

        val candidates = ANY_NUMBER.findAll(normalized)
            .map { it.groupValues[1] }
            .filterNot { looksLikeYearOrDate(it) }
            .toList()

        return candidates.firstOrNull { it.length == 5 || it.length == 6 }
            ?: candidates.firstOrNull { it.length == 4 || it.length == 7 || it.length == 8 }
    }

    private fun looksLikeYearOrDate(value: String): Boolean {
        val number = value.toIntOrNull() ?: return false
        return number in 1300..1500 || number in 1900..2100
    }
}
