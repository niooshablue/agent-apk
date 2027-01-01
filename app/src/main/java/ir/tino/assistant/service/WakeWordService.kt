package ir.tino.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import ir.tino.assistant.MainActivity
import ir.tino.assistant.R
import ir.tino.assistant.TinoApplication
import ir.tino.assistant.system.PermissionUtils
import ir.tino.assistant.system.TinoPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the microphone open for the Persian wake word "تینو".
 * Runs as a microphone foreground service so it can work while the app is closed.
 */
class WakeWordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val container get() = (application as TinoApplication).container
    private val engine get() = container.engine

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            container.applicationScope.launch {
                container.settingsRepository.setWakeWordEnabled(false)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val listenOnly = intent?.action == ACTION_LISTEN
        if (!startForegroundSafe()) {
            stopSelf()
            return START_NOT_STICKY
        }

        engine.onWakeServiceStarted()
        if (listenOnly) {
            // Widget click: listen for a command in the background without opening the app.
            engine.startWidgetListening()
        }
        return START_STICKY
    }

    private fun startForegroundSafe(): Boolean {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
            return true
        } catch (error: Exception) {
            // Android 14+ blocks a microphone foreground service when the app is in the
            // background. Keep the user's setting in that case and retry next time the app
            // opens; only turn the setting off when the microphone permission is gone.
            val hasMic = PermissionUtils.isGranted(this, TinoPermission.RECORD_AUDIO)
            if (!hasMic) {
                container.applicationScope.launch {
                    container.settingsRepository.setWakeWordEnabled(false)
                }
            }
            engine.reportServiceError(
                if (hasMic) {
                    "گوش دادن پس‌زمینه فعلاً ممکن نشد. تینو را دوباره از برنامه روشن کنید."
                } else {
                    "فعال‌سازی گوش دادن پس‌زمینه ممکن نشد. دسترسی میکروفون را بررسی کنید."
                }
            )
            return false
        }
    }

    override fun onDestroy() {
        engine.onWakeServiceStopped()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "گوش دادن تینو",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "نمایش وضعیت فعال بودن دستیار صوتی تینو"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val english = engine.state.value.replyLangEn
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.tino_widget_accent))
            .setContentTitle(if (english) "Tino is listening" else "تینو گوش می‌دهد")
            .setContentText(if (english) "Say “Tino” to activate" else "برای فعال‌سازی بگویید «تینو»")
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, if (english) "Stop" else "توقف", stopPendingIntent)
            .build()
    }

    companion object {
        const val ACTION_STOP = "ir.tino.assistant.action.STOP_WAKE"
        const val ACTION_LISTEN = "ir.tino.assistant.action.LISTEN"
        private const val ACTION_START = "ir.tino.assistant.action.START_WAKE"
        private const val CHANNEL_ID = "tino_wake_word"
        private const val NOTIFICATION_ID = 1401

        fun start(context: Context) {
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun listenIntent(context: Context): Intent {
            return Intent(context, WakeWordService::class.java).setAction(ACTION_LISTEN)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
