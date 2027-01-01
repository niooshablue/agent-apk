package ir.tino.assistant.nlu

import ir.tino.assistant.util.PersianText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {

    @Test
    fun call_withPersianName() {
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("با محمد رضایی تماس بگیر")
        )
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("به محمد رضایی زنگ بزن")
        )
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("تماس با محمد رضایی")
        )
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("زنگ بزن به محمد رضایی")
        )
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("لطفاً با محمد رضایی تماس بگیر")
        )
    }

    @Test
    fun call_withPersianDigits() {
        assertEquals(
            CommandIntent.Call("09123456789"),
            CommandParser.parse("با ۰۹۱۲۳۴۵۶۷۸۹ تماس بگیر")
        )
        assertEquals(
            CommandIntent.Call("09123456789"),
            CommandParser.parse("به شماره ۰۹۱۲۳۴۵۶۷۸۹ زنگ بزن")
        )
        assertEquals(
            CommandIntent.Call("09123456789"),
            CommandParser.parse("با شماره تلفن ۰۹۱۲۳۴۵۶۷۸۹ تماس بگیر")
        )
    }

    @Test
    fun call_withArabicLetterVariants() {
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("با محمد رضائي تماس بگير")
        )
    }

    @Test
    fun otp_readAndCopy() {
        assertEquals(
            CommandIntent.Otp(read = true, copy = true),
            CommandParser.parse("کد تایید در آخرین پیامک دریافتی را بخوان یا کپی کن")
        )
        assertEquals(
            CommandIntent.Otp(read = true, copy = true),
            CommandParser.parse("کد تأیید را بخوان و کپی کن")
        )
    }

    @Test
    fun otp_readOnly() {
        assertEquals(
            CommandIntent.Otp(read = true, copy = false),
            CommandParser.parse("کد تایید را بخوان")
        )
        assertEquals(
            CommandIntent.Otp(read = true, copy = false),
            CommandParser.parse("کد تایید")
        )
    }

    @Test
    fun otp_copyOnly() {
        assertEquals(
            CommandIntent.Otp(read = false, copy = true),
            CommandParser.parse("کد تایید را کپی کن")
        )
        assertEquals(
            CommandIntent.Otp(read = false, copy = true),
            CommandParser.parse("کد تایید را فقط کپی کن")
        )
    }

    @Test
    fun readLastSms() {
        assertEquals(
            CommandIntent.ReadLastSms(read = true, copy = false),
            CommandParser.parse("آخرین پیامک دریافتی را بخوان")
        )
        assertEquals(
            CommandIntent.ReadLastSms(read = false, copy = true),
            CommandParser.parse("آخرین پیامک را کپی کن")
        )
    }

    @Test
    fun sendSms() {
        assertEquals(
            CommandIntent.SendSms("محمد رضایی", "فردا میام"),
            CommandParser.parse("به محمد رضایی پیامک بده که فردا میام")
        )
        assertEquals(
            CommandIntent.SendSms("محمد رضایی", "فردا ساعت 5 میام"),
            CommandParser.parse("به محمد رضایی پیام بده که فردا ساعت ۵ میام")
        )
        assertEquals(
            CommandIntent.SendSms("محمد رضایی", ""),
            CommandParser.parse("به محمد رضایی پیامک بده")
        )
        assertEquals(
            CommandIntent.SendSms("محمد رضایی", "سلام"),
            CommandParser.parse("پیامک به محمد رضایی بده که سلام")
        )
    }

    @Test
    fun smallTalkCommands() {
        assertEquals(CommandIntent.TimeNow, CommandParser.parse("ساعت چند است؟"))
        assertEquals(CommandIntent.TimeNow, CommandParser.parse("الان ساعت چنده"))
        assertEquals(CommandIntent.DateNow, CommandParser.parse("امروز چند شنبه است؟"))
        assertEquals(CommandIntent.DateNow, CommandParser.parse("تاریخ امروز چیه"))
        assertEquals(CommandIntent.BatteryStatus, CommandParser.parse("شارژ باتری چقدر است؟"))
        assertEquals(CommandIntent.Help, CommandParser.parse("چه کارهایی می‌تونی انجام بدی؟"))
    }

    @Test
    fun additionalSmallTalkCommands() {
        assertEquals(CommandIntent.TimeNow, CommandParser.parse("ساعت چنده؟"))
        assertEquals(CommandIntent.TimeNow, CommandParser.parse("ساعت چقدره"))
        assertEquals(CommandIntent.DateNow, CommandParser.parse("امروز چندومه؟"))
        assertEquals(CommandIntent.DateNow, CommandParser.parse("امروز چندمه"))
        assertEquals(CommandIntent.DateNow, CommandParser.parse("تاریخ امروز را بگو"))
        assertEquals(CommandIntent.BatteryStatus, CommandParser.parse("گوشی چقدر شارژ داره؟"))
        assertEquals(CommandIntent.BatteryStatus, CommandParser.parse("شارژ گوشی چقدره"))
    }

    @Test
    fun musicCommands() {
        assertEquals(CommandIntent.PlayRandomMusic, CommandParser.parse("یک آهنگ پخش کن"))
        assertEquals(CommandIntent.PlayRandomMusic, CommandParser.parse("یه آهنگ تصادفی پخش کن"))
        assertEquals(CommandIntent.PlayRandomMusic, CommandParser.parse("موسیقی بزن"))
        assertEquals(CommandIntent.PlayLastMusic, CommandParser.parse("آخرین آهنگ را پخش کن"))
        assertEquals(CommandIntent.PlayLastMusic, CommandParser.parse("آخرین موزیک رو بزن"))
        assertEquals(CommandIntent.StopMusic, CommandParser.parse("موسیقی را قطع کن"))
        assertEquals(CommandIntent.StopMusic, CommandParser.parse("آهنگ رو نگه دار"))
    }

    @Test
    fun openAppCommands() {
        assertEquals(CommandIntent.OpenApp("تلگرام"), CommandParser.parse("تلگرام را باز کن"))
        assertEquals(CommandIntent.OpenApp("تلگرام"), CommandParser.parse("تلگرام رو باز کن"))
        assertEquals(CommandIntent.OpenApp("تلگرام"), CommandParser.parse("برنامه تلگرام را باز کن"))
        assertEquals(CommandIntent.OpenApp("اینستاگرام"), CommandParser.parse("اینستاگرام را باز کن"))
        assertEquals(CommandIntent.OpenApp("ویدیو"), CommandParser.parse("باز کن ویدیو"))
        assertEquals(CommandIntent.OpenApp("telegram"), CommandParser.parse("open Telegram"))
    }

    @Test
    fun wakeWordIsRemovedFromCommand() {
        assertEquals(CommandIntent.TimeNow, CommandParser.parse("تینو، ساعت چند است؟"))
        assertEquals(
            CommandIntent.Call("محمد رضایی"),
            CommandParser.parse("سلام تینو جان، با محمد رضایی تماس بگیر")
        )
    }

    @Test
    fun stopCommands() {
        assertEquals(CommandIntent.Stop, CommandParser.parse("خداحافظ تینو"))
        assertEquals(CommandIntent.Stop, CommandParser.parse("توقف"))
        assertEquals(CommandIntent.Stop, CommandParser.parse("ساکت شو"))
    }

    @Test
    fun unknownCommands() {
        assertEquals(CommandIntent.Unknown, CommandParser.parse("امروز هوا چطور است؟"))
        assertEquals(CommandIntent.Unknown, CommandParser.parse(""))
    }

    @Test
    fun wakeWordDetection() {
        assertTrue(PersianText.containsWakeWord("تینو"))
        assertTrue(PersianText.containsWakeWord("سلام تینو جان"))
        assertTrue(PersianText.containsWakeWord("تینو، پیامک را بخوان"))
        assertFalse(PersianText.containsWakeWord("تینا"))
        assertFalse(PersianText.containsWakeWord("سلام"))
    }
}
