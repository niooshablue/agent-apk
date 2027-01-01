package ir.tino.assistant.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object PersianDateTime {

    private val WEEKDAYS = arrayOf(
        "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه"
    )

    private val MONTHS = arrayOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    data class JalaliDate(val year: Int, val month: Int, val day: Int)

    data class PersianNow(
        val weekday: String,
        val dateDisplay: String,
        val dateSpeech: String,
        val timeDisplay: String,
        val timeSpeech: String,
        val dateSpeechEn: String,
        val timeSpeechEn: String
    )

    fun toJalali(gregorianYear: Int, gregorianMonth: Int, gregorianDay: Int): JalaliDate {
        val daysInPreviousMonths = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gregorianMonth > 2) gregorianYear + 1 else gregorianYear
        var days = 355666 + (365 * gregorianYear) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
            ((gy2 + 399) / 400) + gregorianDay + daysInPreviousMonths[gregorianMonth - 1]

        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm: Int
        val jd: Int
        if (days < 186) {
            jm = 1 + (days / 31)
            jd = 1 + (days % 31)
        } else {
            jm = 7 + ((days - 186) / 30)
            jd = 1 + ((days - 186) % 30)
        }
        return JalaliDate(jy, jm, jd)
    }

    fun now(calendar: Calendar = Calendar.getInstance()): PersianNow {
        val jalali = toJalali(
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        val weekday = WEEKDAYS[calendar.get(Calendar.DAY_OF_WEEK) - 1]
        val day = PersianText.toPersianDigits(jalali.day.toString())
        val month = MONTHS[jalali.month - 1]
        val year = PersianText.toPersianDigits(jalali.year.toString())

        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val hourText = PersianText.toPersianDigits(hour.toString())
        val minuteText = PersianText.toPersianDigits(minute.toString())
        val timeDisplay = PersianText.toPersianDigits(String.format(Locale.US, "%02d:%02d", hour, minute))
        val timeSpeech = when {
            minute == 0 -> "الان ساعت $hourText است."
            minute == 30 -> "الان ساعت $hourText و نیم است."
            else -> "الان ساعت $hourText و $minuteText دقیقه است."
        }
        val dateDisplay = "$weekday $day $month $year"
        val dateSpeech = "امروز $weekday $day $month $year است."

        val timeFormat = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = calendar.timeZone }
        val dateFormat = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).apply { timeZone = calendar.timeZone }
        val timeSpeechEn = "The time is ${timeFormat.format(calendar.time)}."
        val dateSpeechEn = "Today is ${dateFormat.format(calendar.time)}."
        return PersianNow(
            weekday = weekday,
            dateDisplay = dateDisplay,
            dateSpeech = dateSpeech,
            timeDisplay = timeDisplay,
            timeSpeech = timeSpeech,
            dateSpeechEn = dateSpeechEn,
            timeSpeechEn = timeSpeechEn
        )
    }
}
