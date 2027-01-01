package ir.tino.assistant.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager

enum class CallOutcome {
    PLACED,
    DIALER_ONLY,
    FAILED
}

class CallHelper(private val context: Context) {

    fun placeCall(number: String, appVisible: Boolean): CallOutcome {
        if (!PermissionUtils.isGranted(context, TinoPermission.CALL_PHONE)) return CallOutcome.FAILED
        val uri = Uri.fromParts("tel", number, null)

        // When Tino is visible, the system phone app can be opened directly.
        if (appVisible) {
            val started = runCatching {
                context.startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (started) return CallOutcome.PLACED
        }

        // From the background (wake word), TelecomManager can place the call without opening our UI.
        val placedByTelecom = runCatching {
            val telecom = context.getSystemService(TelecomManager::class.java) ?: return@runCatching false
            val extras = Bundle().apply {
                putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, false)
            }
            telecom.placeCall(uri, extras)
            true
        }.getOrDefault(false)
        if (placedByTelecom) return CallOutcome.PLACED

        val dialerOpened = runCatching {
            context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        return if (dialerOpened) CallOutcome.DIALER_ONLY else CallOutcome.FAILED
    }
}
