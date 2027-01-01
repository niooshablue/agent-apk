package ir.tino.assistant.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

enum class TinoPermission(
    val permission: String,
    val title: String,
    val titleEn: String,
    val description: String,
    val isCore: Boolean = true
) {
    RECORD_AUDIO(
        Manifest.permission.RECORD_AUDIO,
        "میکروفون",
        "Microphone",
        "شنیدن دستورها و فعال‌سازی با صدای «تینو»"
    ),
    READ_CONTACTS(
        Manifest.permission.READ_CONTACTS,
        "مخاطبین",
        "Contacts",
        "پیدا کردن مخاطب با نام فارسی برای تماس و پیامک"
    ),
    CALL_PHONE(
        Manifest.permission.CALL_PHONE,
        "تماس تلفنی",
        "Phone calls",
        "شماره‌گیری مستقیم برای مخاطب انتخاب‌شده"
    ),
    READ_SMS(
        Manifest.permission.READ_SMS,
        "خواندن پیامک",
        "Reading SMS",
        "خواندن آخرین پیامک دریافتی و پیدا کردن کد تأیید"
    ),
    SEND_SMS(
        Manifest.permission.SEND_SMS,
        "ارسال پیامک",
        "Sending SMS",
        "ارسال پیام پس از تأیید شما"
    ),
    READ_MEDIA_AUDIO(
        Manifest.permission.READ_MEDIA_AUDIO,
        "فایل‌های صوتی",
        "Audio files",
        "پیدا کردن آهنگ‌های گوشی برای پخش با فرمان صوتی"
    ),
    POST_NOTIFICATIONS(
        Manifest.permission.POST_NOTIFICATIONS,
        "اعلان‌ها",
        "Notifications",
        "نمایش وضعیت گوش دادن تینو در پس‌زمینه"
    )
}

object PermissionUtils {

    fun isGranted(context: Context, permission: TinoPermission): Boolean {
        return ContextCompat.checkSelfPermission(context, permission.permission) == PackageManager.PERMISSION_GRANTED
    }

    fun missing(context: Context): List<TinoPermission> {
        return TinoPermission.entries.filter { !isGranted(context, it) }
    }

    fun allPermissionNames(): Array<String> = TinoPermission.entries.map { it.permission }.toTypedArray()
}
