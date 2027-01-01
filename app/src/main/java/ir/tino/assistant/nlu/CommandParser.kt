package ir.tino.assistant.nlu

import ir.tino.assistant.util.PersianText

sealed interface CommandIntent {
    data class Call(val query: String) : CommandIntent
    data class ReadLastSms(val read: Boolean, val copy: Boolean) : CommandIntent
    data class Otp(val read: Boolean, val copy: Boolean) : CommandIntent
    data class SendSms(val recipient: String, val message: String) : CommandIntent
    data object TimeNow : CommandIntent
    data object DateNow : CommandIntent
    data object BatteryStatus : CommandIntent
    data object PlayRandomMusic : CommandIntent
    data object PlayLastMusic : CommandIntent
    data object StopMusic : CommandIntent
    data class OpenApp(val query: String) : CommandIntent
    data object Help : CommandIntent
    data object Stop : CommandIntent
    data object Unknown : CommandIntent
}

object CommandParser {

    private val SMS_WORDS = listOf("پیامک", "پیام", "اس ام اس", "sms", "مسیج", "مسج")
    private val SMS_WORD_REGEX = "(?:پیامک|پیام|اس ام اس|sms|مسیج|مسج)"
    private val READ_WORDS = listOf("بخوان", "بخون", "خواندن", "بخوانید", "قرائت", "برایم بخوان")
    private val COPY_WORDS = listOf("کپی", "کاپی", "انتقال")
    private val SEND_VERB_REGEX = "(?:ارسال کن|ارسال کنید|بفرست|بفرستید|بزن|بزنید|بده|بدهید|کن|کنید)"
    private val SEND_VERB_ANYWHERE = Regex("(?:ارسال کن|ارسال کنید|بفرست|بفرستید|بزن|بزنید|بده|بدهید)(?:\\s|$)")
    private val DIRECT_SEND = Regex("$SMS_WORD_REGEX\\s+(?:کن|کنید)(?:\\s|$)")

    private val STOP_EXACT = setOf(
        "توقف", "تمام", "بسه", "کافیه", "خداحافظ", "فعلا", "بای", "ساکت", "ساکت شو",
        "ساکت باش", "بسه دیگه", "کافیه دیگه", "تمومه", "فعلا خداحافظ", "بای بای",
        "لغو کن", "بیخیال", "ولش کن", "منظورم نبود", "کنسل", "توقف کن", "خداحافظی"
    )

    private val CALL_FILLERS = listOf("لطفا", "میشه", "میتونی", "میخوام", "میخواهم", "برای من", "سریع")

    fun parse(raw: String): CommandIntent {
        val normalized = PersianText.stripWakePrefix(PersianText.normalize(raw))
        if (normalized.isBlank()) return CommandIntent.Unknown
        if (isStop(normalized)) return CommandIntent.Stop
        if (isHelp(normalized)) return CommandIntent.Help

        val sendIntent = parseSendSms(normalized)
        if (sendIntent != null) return sendIntent
        if (looksLikeSendSms(normalized)) return CommandIntent.Unknown

        val tokens = normalized.split(" ").toSet()
        val smsMentioned = SMS_WORDS.any { normalized.contains(it) }
        val readVerb = READ_WORDS.any { normalized.contains(it) }
        val copyVerb = COPY_WORDS.any { normalized.contains(it) }
        val codeMentioned = "کد" in tokens ||
            "کدش" in tokens ||
            normalized.contains("رمز") ||
            normalized.contains("otp") ||
            normalized.contains("passcode") ||
            Regex("(^|\\s)code(\\s|$)").containsMatchIn(normalized) ||
            Regex("(^|\\s)pin(\\s|$)").containsMatchIn(normalized)

        if (codeMentioned) {
            val read = readVerb || !copyVerb
            return CommandIntent.Otp(read = read, copy = copyVerb)
        }

        if (smsMentioned) {
            val read = readVerb || !copyVerb
            return CommandIntent.ReadLastSms(read = read, copy = copyVerb)
        }

        if (normalized.contains("شارژ") || normalized.contains("باتری")) {
            return CommandIntent.BatteryStatus
        }

        if (isTimeQuestion(normalized)) return CommandIntent.TimeNow
        if (isDateQuestion(normalized)) return CommandIntent.DateNow

        val musicIntent = parseMusic(normalized)
        if (musicIntent != null) return musicIntent

        val appQuery = parseOpenApp(normalized)
        if (appQuery != null) return CommandIntent.OpenApp(appQuery)

        val callName = parseCall(normalized)
        if (callName != null) return CommandIntent.Call(callName)

        return CommandIntent.Unknown
    }

    private fun isStop(normalized: String): Boolean {
        if (normalized in STOP_EXACT) return true
        val prefixes = listOf("خداحافظ", "ساکت", "بسه", "کافیه", "فعلا", "بای بای")
        return prefixes.any { normalized == it || normalized.startsWith("$it ") }
    }

    private fun isHelp(normalized: String): Boolean {
        return normalized.contains("چه کار") ||
            normalized.contains("چیکار") ||
            normalized.contains("چی کار") ||
            normalized.contains("راهنما") ||
            normalized.contains("کمک") ||
            normalized.contains("چه دستور") ||
            normalized.contains("چی بلدی") ||
            Regex("(^|\\s)help(\\s|$)").containsMatchIn(normalized)
    }

    private fun isTimeQuestion(normalized: String): Boolean {
        return normalized.contains("ساعت چند") ||
            normalized.contains("ساعت چنده") ||
            normalized.contains("چه ساعتی") ||
            normalized.contains("ساعت چقدر") ||
            normalized.contains("ساعت رو") ||
            normalized.contains("ساعت را") ||
            normalized == "ساعت" ||
            Regex("(^|\\s)time(\\s|$)").containsMatchIn(normalized)
    }

    private fun isDateQuestion(normalized: String): Boolean {
        return normalized.contains("تاریخ") ||
            normalized.contains("چند شنبه") ||
            normalized.contains("چندشنبه") ||
            normalized.contains("چندم") ||
            normalized.contains("چندوم") ||
            normalized.contains("چندمه") ||
            normalized.contains("چه تاریخ") ||
            normalized.contains("چه روزی") ||
            normalized.contains("چه روزیه") ||
            normalized.contains("روز چند")
    }

    private val MUSIC_WORDS = listOf("آهنگ", "موسیقی", "موزیک", "music", "song")
    private val MUSIC_STOP_WORDS = listOf(
        "قطع", "توقف", "متوقف", "نگه دار", "نگهدار", "خاموش", "بس کن", "ببند"
    )
    private val MUSIC_LAST_WORDS = listOf("آخرین", "آخر", "قبلی", "اخیر", "همین آخری")
    private val MUSIC_PLAY_WORDS = listOf(
        "پخش", "بزن", "بذار", "بگذار", "بشنو", "پلی", "شروع", "تصادفی", "رندوم", "شانسی"
    )

    private fun parseMusic(normalized: String): CommandIntent? {
        if (MUSIC_WORDS.none { normalized.contains(it) }) return null
        if (MUSIC_STOP_WORDS.any { normalized.contains(it) }) return CommandIntent.StopMusic
        if (MUSIC_LAST_WORDS.any { normalized.contains(it) }) return CommandIntent.PlayLastMusic
        if (MUSIC_PLAY_WORDS.any { normalized.contains(it) }) return CommandIntent.PlayRandomMusic
        return null
    }

    private val OPEN_APP_PATTERNS = listOf(
        Regex("^(?:برنامه|اپ|اپلیکیشن)\\s+(.+?)\\s+(?:را|رو)\\s+(?:باز|اجرا)\\s*کن(?:ید)?$"),
        Regex("^(.+?)\\s+(?:را|رو)\\s+(?:باز|اجرا)\\s*کن(?:ید)?$"),
        Regex("^(?:باز|اجرا)\\s*کن(?:ید)?\\s+(?:برنامه|اپ|اپلیکیشن)?\\s*(.+?)(?:\\s+(?:را|رو))?$"),
        Regex("^(?:open|launch)\\s+(.+)$")
    )

    private fun parseOpenApp(normalized: String): String? {
        var text = normalized
        for (filler in CALL_FILLERS) {
            if (text.startsWith("$filler ")) text = text.removePrefix("$filler ").trim()
        }
        for (pattern in OPEN_APP_PATTERNS) {
            val match = pattern.find(text) ?: continue
            val name = match.groupValues[1]
                .trim()
                .removePrefix("برنامه ")
                .removePrefix("اپ ")
                .removePrefix("اپلیکیشن ")
                .trim()
            if (name.isNotBlank() && name.length <= 40) return name
        }
        return null
    }

    private fun looksLikeSendSms(normalized: String): Boolean {
        if (SMS_WORDS.none { normalized.contains(it) }) return false
        return SEND_VERB_ANYWHERE.containsMatchIn(normalized) || DIRECT_SEND.containsMatchIn(normalized)
    }

    private fun parseSendSms(normalized: String): CommandIntent.SendSms? {
        if (SMS_WORDS.none { normalized.contains(it) }) return null
        val smsWord = SMS_WORD_REGEX
        val verb = SEND_VERB_REGEX
        val tail = "(?:\\s+(?:که|با متن|با این متن|به این متن|متن))?\\s*(.*)"
        val patterns = listOf(
            Regex("(?:به|برای)\\s+(.+?)\\s+$smsWord\\s+$verb$tail"),
            Regex("$smsWord\\s+(?:را\\s+)?(?:به|برای)\\s+(.+?)\\s+$verb$tail"),
            Regex("$smsWord\\s+$verb\\s+(?:به|برای)\\s+(.+?)$tail")
        )
        for (pattern in patterns) {
            val match = pattern.find(normalized) ?: continue
            val recipient = cleanRecipient(match.groupValues[1])
            if (recipient.isNotBlank()) {
                return CommandIntent.SendSms(recipient = recipient, message = match.groupValues[2].trim())
            }
        }
        return null
    }

    private fun parseCall(normalized: String): String? {
        val callWords = listOf("تماس", "زنگ", "کال", "call")
        if (callWords.none { normalized.contains(it) }) return null

        var text = normalized
        var changed = true
        while (changed) {
            changed = false
            for (filler in CALL_FILLERS) {
                if (text.startsWith("$filler ")) {
                    text = text.removePrefix("$filler ").trim()
                    changed = true
                }
            }
        }

        val patterns = listOf(
            Regex("(?:تماس بگیر|تماس کن|تماس|زنگ بزن|زنگ|کال کن|کال)\\s+(?:با|به)\\s+(.+)"),
            Regex("(?:با|به)\\s+(.+?)\\s+(?:تماس بگیر|تماس کن|تماس|زنگ بزن|زنگ|کال کن|کال)"),
            Regex("(?:شماره|شماره تلفن)\\s+(.+?)\\s+(?:را\\s+)?(?:بگیر|زنگ بزن|تماس بگیر|تماس)")
        )

        for (pattern in patterns) {
            val match = pattern.find(text) ?: continue
            val name = cleanRecipient(match.groupValues[1])
            if (name.isNotBlank()) return name
        }
        return null
    }

    private fun cleanRecipient(raw: String): String {
        var name = raw.trim()
        val trailingWords = listOf("را", "لطفا", "بگیر", "بگیرید", "بزن", "کن", "بده")
        val leadingWords = listOf("شماره تلفن", "شماره", "تلفن", "با", "به", "از", "برای")
        var changed = true
        while (changed) {
            changed = false
            for (word in trailingWords) {
                if (name.endsWith(" $word")) {
                    name = name.removeSuffix(" $word").trim()
                    changed = true
                } else if (name == word) {
                    name = ""
                    changed = true
                }
            }
            for (word in leadingWords) {
                if (name.startsWith("$word ")) {
                    name = name.removePrefix("$word ").trim()
                    changed = true
                }
            }
        }
        return name.trim()
    }
}
