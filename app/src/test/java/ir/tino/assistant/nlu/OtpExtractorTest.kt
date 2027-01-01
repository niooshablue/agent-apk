package ir.tino.assistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpExtractorTest {

    @Test
    fun extractsCodeWithPersianDigits() {
        assertEquals("12345", OtpExtractor.extract("کد تایید شما: ۱۲۳۴۵ است."))
        assertEquals("849201", OtpExtractor.extract("رمز ورود: ۸۴۹۲۰۱"))
    }

    @Test
    fun extractsEnglishOtp() {
        assertEquals("482913", OtpExtractor.extract("Your verification code is 482913"))
        assertEquals("77120", OtpExtractor.extract("OTP: 77120"))
    }

    @Test
    fun prefersCodeNearKeywordOverEarlierNumbers() {
        val sms = "مبلغ ۵۰۰۰۰ ریال از حساب شما کسر شد. کد تایید: ۷۲۹۱۴"
        assertEquals("72914", OtpExtractor.extract(sms))
    }

    @Test
    fun fallsBackToStandaloneCode() {
        assertEquals("55123", OtpExtractor.extract("فقط 55123 را وارد کنید"))
    }

    @Test
    fun ignoresMessageWithoutCode() {
        assertNull(OtpExtractor.extract("سلام، حال شما چطور است؟"))
    }
}
