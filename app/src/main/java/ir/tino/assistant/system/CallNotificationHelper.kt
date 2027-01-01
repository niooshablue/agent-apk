package ir.tino.assistant.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.tino.assistant.R

/**
 * Shows a tappable call notification when a direct call is not possible.
 * Tapping the notification starts the call from a user action, which Android allows
 * even when the app is in the background.
 */
class CallNotificationHelper(private val context: Context) {

    private val appContext = context.applicationContext

    fun showCallNotification(displayName: String, number: String): Boolean {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return false
        val compat = NotificationManagerCompat.from(appContext)
        if (!compat.areNotificationsEnabled()) return false
        if (!PermissionUtils.isGranted(appContext, TinoPermission.POST_NOTIFICATIONS)) return false
        ensureChannel(manager)

        val uri = Uri.fromParts("tel", number, null)
        val callPendingIntent = PendingIntent.getActivity(
            appContext,
            requestCode("call", number),
            Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dialPendingIntent = PendingIntent.getActivity(
            appContext,
            requestCode("dial", number),
            Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val name = displayName.trim().ifEmpty { "مخاطب" }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(appContext, R.color.tino_widget_accent))
            .setContentTitle("تماس با $name")
            .setContentText("برای تماس روی همین اعلان بزنید")
            .setContentIntent(callPendingIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "تماس", callPendingIntent)
            .addAction(0, "شماره‌گیر", dialPendingIntent)
            .build()

        return runCatching {
            compat.notify(NOTIFICATION_ID_BASE + number.hashCode(), notification)
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "تماس تلفنی",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "اعلان قابل لمس برای تماس وقتی شماره‌گیری مستقیم ممکن نیست"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun requestCode(kind: String, number: String): Int {
        return ("$kind:$number").hashCode() and 0x7FFFFFFF
    }

    companion object {
        private const val CHANNEL_ID = "tino_call"
        private const val NOTIFICATION_ID_BASE = 2400
    }
}
