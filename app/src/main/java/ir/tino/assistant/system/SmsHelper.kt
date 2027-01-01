package ir.tino.assistant.system

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

data class SmsItem(
    val sender: String,
    val body: String,
    val date: Long
)

sealed interface SmsSendResult {
    data object Sent : SmsSendResult
    data object NoRadio : SmsSendResult
    data class Failed(val errorCode: Int? = null) : SmsSendResult
}

class SmsHelper(private val context: Context) {

    fun latestInbox(): SmsItem? {
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        return runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val sender = cursor.getString(cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)).orEmpty()
                val body = cursor.getString(cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)).orEmpty()
                val date = cursor.getLong(cursor.getColumnIndexOrThrow(Telephony.Sms.DATE))
                SmsItem(sender = sender, body = body, date = date)
            }
        }.getOrNull()
    }

    /**
     * Sends an SMS and waits for the radio result, so the UI reports success only
     * when the system actually accepted the message.
     */
    suspend fun sendSms(number: String, text: String): SmsSendResult {
        if (text.isBlank()) return SmsSendResult.Failed()
        val appContext = context.applicationContext
        if (!PermissionUtils.isGranted(appContext, TinoPermission.SEND_SMS)) {
            return SmsSendResult.Failed()
        }
        if (!appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            return SmsSendResult.NoRadio
        }
        val manager = appContext.getSystemService(SmsManager::class.java) ?: return SmsSendResult.NoRadio
        val parts = runCatching { manager.divideMessage(text) }.getOrNull()
        if (parts.isNullOrEmpty()) return SmsSendResult.Failed()

        val action = "${appContext.packageName}.action.SMS_SENT_${requestCode.incrementAndGet()}"
        val sentIntent = PendingIntent.getBroadcast(
            appContext,
            requestCode.incrementAndGet(),
            Intent(action).setPackage(appContext.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val result = withTimeoutOrNull(SMS_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val remaining = AtomicInteger(parts.size)
                val firstError = AtomicInteger(SmsManager.RESULT_ERROR_NONE)
                var done = false
                var receiver: BroadcastReceiver? = null
                val unregister = {
                    receiver?.let { current -> runCatching { appContext.unregisterReceiver(current) } }
                    Unit
                }
                fun complete(outcome: SmsSendResult) {
                    if (done) return
                    done = true
                    unregister()
                    if (continuation.isActive) continuation.resume(outcome)
                }

                receiver = object : BroadcastReceiver() {
                    override fun onReceive(receiverContext: Context?, intent: Intent?) {
                        val code = resultCode
                        if (code != SmsManager.RESULT_ERROR_NONE &&
                            firstError.get() == SmsManager.RESULT_ERROR_NONE
                        ) {
                            firstError.set(code)
                        }
                        if (remaining.decrementAndGet() <= 0) {
                            val error = firstError.get()
                            complete(
                                if (error == SmsManager.RESULT_ERROR_NONE) SmsSendResult.Sent
                                else SmsSendResult.Failed(error)
                            )
                        }
                    }
                }

                val registered = runCatching {
                    ContextCompat.registerReceiver(
                        appContext,
                        receiver,
                        IntentFilter(action),
                        ContextCompat.RECEIVER_NOT_EXPORTED
                    )
                }.isSuccess
                if (!registered) {
                    complete(SmsSendResult.Failed())
                    return@suspendCancellableCoroutine
                }
                continuation.invokeOnCancellation { unregister() }

                val sendResult = runCatching {
                    if (parts.size > 1) {
                        manager.sendMultipartTextMessage(
                            number,
                            null,
                            parts,
                            ArrayList(parts.map { sentIntent }),
                            null
                        )
                    } else {
                        manager.sendTextMessage(number, null, text, sentIntent, null)
                    }
                }
                if (sendResult.isFailure) {
                    complete(SmsSendResult.Failed())
                }
            }
        }
        return result ?: SmsSendResult.Failed()
    }

    companion object {
        private const val SMS_TIMEOUT_MS = 30_000L
        private val requestCode = AtomicInteger(4100)
    }
}
