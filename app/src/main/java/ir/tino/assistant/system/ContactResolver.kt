package ir.tino.assistant.system

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import ir.tino.assistant.util.PersianText
import kotlin.math.max

data class ContactCandidate(
    val name: String,
    val number: String
)

sealed interface ContactLookupResult {
    data class Found(val contact: ContactCandidate) : ContactLookupResult
    data class Ambiguous(val options: List<ContactCandidate>) : ContactLookupResult
    data class NotFound(val query: String, val suggestions: List<ContactCandidate>) : ContactLookupResult
    data object NoPermission : ContactLookupResult
}

class ContactResolver(private val context: Context) {

    fun lookup(rawQuery: String): ContactLookupResult {
        normalizePhoneInput(rawQuery)?.let { phone ->
            return ContactLookupResult.Found(
                ContactCandidate(
                    name = "شماره ${PersianText.toPersianDigits(phone)}",
                    number = phone
                )
            )
        }

        if (!PermissionUtils.isGranted(context, TinoPermission.READ_CONTACTS)) {
            return ContactLookupResult.NoPermission
        }
        val contacts = runCatching { loadContacts() }.getOrElse { return ContactLookupResult.NoPermission }
        val normalizedQuery = PersianText.normalize(rawQuery)
        val transliteratedQuery = Transliteration.normalizeToPersian(normalizedQuery)
        if (contacts.isEmpty() || normalizedQuery.isBlank()) {
            return ContactLookupResult.NotFound(normalizedQuery, emptyList())
        }

        val query = stripHonorifics(normalizedQuery)
        val scored = contacts
            .map { it to score(query, it.name) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<ContactCandidate, Int>> { it.second }.thenBy { it.first.name })

        if (scored.isEmpty()) {
            val suggestions = contacts
                .map { it to suggestionScore(query, it.name) }
                .filter { it.second >= 45 }
                .sortedByDescending { it.second }
                .map { it.first }
                .distinctBy { PersianText.normalizeCompact(it.name) to PersianText.digitsOnly(it.number) }
                .take(3)
            return ContactLookupResult.NotFound(rawQuery.trim(), suggestions)
        }

        val bestScore = scored.first().second
        val top = scored.takeWhile { bestScore - it.second <= 3 }.map { it.first }
        val exact = top.filter { score(query, it.name) >= 100 }

        if (exact.size == 1) return ContactLookupResult.Found(exact.first())

        if (exact.size > 1) {
            val options = exact
                .distinctBy { PersianText.normalizeCompact(it.name) to PersianText.digitsOnly(it.number) }
                .take(4)
            return if (options.size == 1) ContactLookupResult.Found(options.first())
            else ContactLookupResult.Ambiguous(options)
        }

        val options = top
            .distinctBy { PersianText.normalizeCompact(it.name) to PersianText.digitsOnly(it.number) }
            .take(4)
        return if (options.size == 1) ContactLookupResult.Found(options.first())
        else ContactLookupResult.Ambiguous(options)
    }

    fun lookupNameForNumber(rawNumber: String): String? {
        if (!PermissionUtils.isGranted(context, TinoPermission.READ_CONTACTS)) return null
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(rawNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun loadContacts(): List<ContactCandidate> {
        val result = ArrayList<ContactCandidate>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex)?.trim().orEmpty()
                val rawNumber = PersianText.toEnglishDigits(cursor.getString(numberIndex).orEmpty())
                val dialable = rawNumber.filter { it in '0'..'9' || it == '+' || it == '*' || it == '#' }
                if (name.isNotEmpty() && dialable.count { it in '0'..'9' } >= 3) {
                    result.add(ContactCandidate(name, dialable))
                }
            }
        }
        return result.distinctBy { PersianText.normalizeCompact(it.name) to PersianText.digitsOnly(it.number) }
    }

    private fun score(rawQuery: String, rawName: String): Int {
        val spacedQuery = stripHonorifics(PersianText.normalize(rawQuery))
        val compactQuery = spacedQuery.replace(" ", "")
        if (compactQuery.isBlank()) return 0

        val nameVariants = listOf(
            stripHonorifics(PersianText.normalize(rawName)),
            PersianText.normalize(rawName),
            Transliteration.normalizeToPersian(rawName),
            Transliteration.normalizeToFinglish(rawName)
        ).filter { it.isNotBlank() }.distinct()

        var best = 0
        for (spacedName in nameVariants) {
            val compactName = spacedName.replace(" ", "")
            if (compactQuery == compactName) return 100

            if (compactQuery.length >= 2 && compactName.startsWith(compactQuery)) {
                best = max(best, 90 - minOf(6, compactName.length - compactQuery.length))
            }
            if (compactName.length >= 3 && compactQuery.startsWith(compactName)) {
                best = max(best, 82)
            }
            if (compactQuery.length >= 3 && compactName.contains(compactQuery)) {
                best = max(best, 76)
            }

            val queryTokens = spacedQuery.split(" ").filter { it.isNotBlank() }.map { it.replace(" ", "") }
            val nameTokens = spacedName.split(" ").filter { it.isNotBlank() }.map { it.replace(" ", "") }
            if (queryTokens.size > 1) {
                val allContained = queryTokens.all { qt ->
                    nameTokens.any { nt -> nt.contains(qt) || (qt.contains(nt) && nt.length >= 3) }
                }
                if (allContained && queryTokens.sumOf { it.length } >= 4) {
                    best = max(best, 88)
                }
            }

            val similarity = similarity(compactQuery, compactName)
            if (similarity >= 0.8f) {
                best = max(best, (similarity * 72f).toInt().coerceAtMost(79))
            }
        }
        return best
    }

    private fun suggestionScore(rawQuery: String, rawName: String): Int {
        val querySpaced = stripHonorifics(PersianText.normalize(rawQuery))
        val nameSpaced = stripHonorifics(PersianText.normalize(rawName))
        val compactQuery = querySpaced.replace(" ", "")
        val compactName = nameSpaced.replace(" ", "")
        if (compactQuery.isBlank() || compactName.isBlank()) return 0

        val similarity = similarity(compactQuery, compactName)
        var result = if (similarity >= 0.5f) (similarity * 100f).toInt() else 0

        val queryTokens = querySpaced.split(" ").filter { it.isNotBlank() }
        val nameTokens = nameSpaced.split(" ").filter { it.isNotBlank() }
        if (queryTokens.isNotEmpty()) {
            val shared = queryTokens.count { qt ->
                nameTokens.any { nt -> nt == qt || nt.contains(qt) || (qt.contains(nt) && nt.length >= 3) }
            }
            result = max(result, (shared * 100 / queryTokens.size) - 15)
        }
        return result
    }

    companion object {
        fun isPhoneNumber(input: String): Boolean = normalizePhoneInput(input) != null

        fun normalizePhoneInput(input: String): String? {
            val compact = PersianText.toEnglishDigits(input.trim()).replace(Regex("[\\s\\-()]"), "")
            if (compact.isEmpty()) return null
            var digits = 0
            for ((index, ch) in compact.withIndex()) {
                when {
                    ch in '0'..'9' -> digits++
                    (ch == '+' && index == 0) || ch == '*' || ch == '#' -> Unit
                    else -> return null
                }
            }
            return if (digits >= 4) compact else null
        }

        fun stripHonorifics(normalized: String): String {
            var s = normalized.trim()
            val titles = listOf(
                "اقای", "آقای", "اقا", "آقا", "خانم", "مهندس", "دکتر", "جناب",
                "سرکار خانم", "سرکار", "استاد", "حاج", "حاجی"
            )
            var changed = true
            while (changed) {
                changed = false
                for (title in titles) {
                    if (s.startsWith("$title ")) {
                        s = s.removePrefix("$title ").trim()
                        changed = true
                    }
                }
            }
            return s
        }

        private fun similarity(a: String, b: String): Float {
            if (a == b) return 1f
            val maxLength = max(a.length, b.length)
            if (maxLength == 0) return 0f
            return 1f - (levenshtein(a, b).toFloat() / maxLength.toFloat())
        }

        private fun levenshtein(a: String, b: String): Int {
            if (a == b) return 0
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            var previous = IntArray(b.length + 1) { it }
            var current = IntArray(b.length + 1)
            for (i in 1..a.length) {
                current[0] = i
                for (j in 1..b.length) {
                    val substitutionCost = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(
                        current[j - 1] + 1,
                        previous[j] + 1,
                        previous[j - 1] + substitutionCost
                    )
                }
                val swap = previous
                previous = current
                current = swap
            }
            return previous[b.length]
        }
    }
}
