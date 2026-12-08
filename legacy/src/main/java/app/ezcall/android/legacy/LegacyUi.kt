package app.ezcall.android.legacy

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal object LegacyUi {
    val navy = Color.rgb(16, 36, 58)
    val teal = Color.rgb(8, 126, 145)
    val muted = Color.rgb(71, 85, 105)
    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density + .5f).toInt()
    fun label(context: Context, resource: Int, size: Float = 15f, bold: Boolean = false) =
        TextView(context).apply {
            setText(resource); textSize = size; setTextColor(if (bold) navy else muted)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(context, 4), 0, dp(context, 8))
        }
    fun card(context: Context, resource: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(context, 16)
        setPadding(p, p, p, p)
        background = GradientDrawable().apply {
            setColor(Color.WHITE); cornerRadius = dp(context, 18).toFloat()
            setStroke(dp(context, 1), Color.rgb(220, 230, 238))
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 12) }
        addView(label(context, resource, 19f, true))
    }
    fun button(context: Context, resource: Int, primary: Boolean = false, action: () -> Unit): Button =
        Button(context).apply {
            setText(resource); isAllCaps = false
            minHeight = dp(context, 52)
            if (primary) {
                backgroundTintList = ColorStateList.valueOf(teal)
                setTextColor(Color.WHITE)
            }
            setOnClickListener { action() }
        }
    fun stateText(context: Context, value: String): String {
        val res = when (value) {
            "Relay stopped" -> R.string.legacy_stopped
            "Starting Bluetooth…" -> R.string.legacy_starting
            "Authenticated iPhone connected" -> R.string.legacy_connected
            "Waiting for paired iPhone" -> R.string.legacy_waiting
            "Scan QR on iPhone" -> R.string.legacy_scan
            "Scan QR on iPhone within two minutes" -> R.string.legacy_scan_time
            "Pairing expired. Start a new relay." -> R.string.legacy_expired
            "Bluetooth turned off. Start a new relay to pair again." -> R.string.legacy_bluetooth_off
            "BLE peripheral mode is unavailable. Check Bluetooth and device support." -> R.string.legacy_ble_error
            else -> null
        }
        return res?.let(context::getString) ?: value
    }
    fun callState(context: Context, state: String?) = context.getString(when (state) {
        "ringing" -> R.string.legacy_ringing
        "dialing" -> R.string.legacy_dialing
        "active" -> R.string.legacy_active
        "held" -> R.string.legacy_held
        else -> R.string.legacy_ending
    })
}
