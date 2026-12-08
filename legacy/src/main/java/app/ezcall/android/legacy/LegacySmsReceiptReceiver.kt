package app.ezcall.android.legacy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Explicit non-exported component; only the one-shot platform PendingIntent carries the receipt. */
class LegacySmsReceiptReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra("token") ?: return
        LegacyRelayService.smsReceipt(token, intent.getIntExtra("part", -1), resultCode)
    }
}
