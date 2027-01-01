package ir.tino.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class PersianDateTimeTest {

    @Test
    fun convertsGregorianToJalali() {
        assertEquals(PersianDateTime.JalaliDate(1405, 10, 11), PersianDateTime.toJalali(2027, 1, 1))
        assertEquals(PersianDateTime.JalaliDate(1403, 1, 1), PersianDateTime.toJalali(2024, 3, 20))
        assertEquals(PersianDateTime.JalaliDate(1404, 1, 1), PersianDateTime.toJalali(2025, 3, 21))
    }

    @Test
    fun formatsTimeInPersian() {
        val calendar = Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 1, 14, 25, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = PersianDateTime.now(calendar)
        assertEquals("۱۴:۲۵", now.timeDisplay)
        assertEquals("الان ساعت ۱۴ و ۲۵ دقیقه است.", now.timeSpeech)
        assertEquals("جمعه ۱۱ دی ۱۴۰۵", now.dateDisplay)
        assertEquals("امروز جمعه ۱۱ دی ۱۴۰۵ است.", now.dateSpeech)
    }
}
