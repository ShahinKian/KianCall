package app.ezcall.android.legacy

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.PhoneNumberUtils
import java.util.UUID

/** API 23 Telecom integration, adapted from the pinned EZcall SenderInCallService. Main thread only. */
class LegacyInCallService : InCallService() {
    private val handler = Handler(Looper.getMainLooper())
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = changed()
        override fun onDetailsChanged(call: Call, details: Call.Details) = changed()
    }
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        entries[call] = UUID.randomUUID().toString()
        call.registerCallback(callback, handler)
        changed()
    }
    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        entries.remove(call)
        changed()
        super.onCallRemoved(call)
    }
    override fun onBringToForeground(showDialpad: Boolean) {
        startActivity(screen())
    }
    override fun onDestroy() {
        entries.keys.toList().forEach { it.unregisterCallback(callback) }
        entries.clear()
        changed()
        super.onDestroy()
    }
    private fun screen() = Intent(this, LegacyCallActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    private fun changed() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ringing = entries.keys.any { it.state == Call.STATE_RINGING }
        if (entries.isEmpty()) manager.cancel(91)
        else {
            val open = PendingIntent.getActivity(this, 91, screen(), PendingIntent.FLAG_IMMUTABLE)
            val notice = Notification.Builder(this).setSmallIcon(android.R.drawable.sym_call_incoming)
                .setContentTitle("KianCall phone").setContentText(if (ringing) "Incoming call" else "Call in progress")
                .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOngoing(true).setContentIntent(open)
                .setPriority(if (ringing) Notification.PRIORITY_MAX else Notification.PRIORITY_DEFAULT)
            if (ringing) notice.setFullScreenIntent(open, true)
            manager.notify(91, notice.build())
        }
        LegacyRelayService.nativeChanged()
    }
    companion object {
        internal val entries = linkedMapOf<Call, String>()
        internal fun roleHeld(context: Context): Boolean =
            (context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage == context.packageName
        internal fun shareable(context: Context, call: Call): Boolean {
            val number = call.details.handle?.takeIf { it.scheme == "tel" }?.schemeSpecificPart ?: return false
            if (number.isBlank() || call.children.isNotEmpty()) return false
            val account = call.details.accountHandle ?: return false
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            return runCatching {
                !PhoneNumberUtils.isLocalEmergencyNumber(context, number) &&
                    telecom.getPhoneAccount(account)?.hasCapabilities(android.telecom.PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true
            }.getOrDefault(false)
        }
        internal fun state(call: Call): String? = when (call.state) {
            Call.STATE_RINGING -> "ringing"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "dialing"
            Call.STATE_ACTIVE -> "active"
            Call.STATE_HOLDING -> "held"
            else -> null
        }
        internal fun answer(call: Call) = call.answer(VideoProfile.STATE_AUDIO_ONLY)
        internal fun end(call: Call) {
            if (call.state == Call.STATE_RINGING) call.reject(false, null)
            else call.disconnect()
        }
    }
}
