package app.ezcall.android.legacy

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.view.WindowManager
import android.widget.*

/** Local controls never depend on the receiver connection or relay service. */
class LegacyCallActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private var rendered: String? = null
    private val tick = object : Runnable {
        override fun run() {
            val calls = LegacyInCallService.entries.keys.toList()
            if (calls.isEmpty()) { finish(); return }
            val key = calls.joinToString { LegacyInCallService.entries[it].orEmpty() + ":" + it.state }
            if (key != rendered) {
                rendered = key
                root.removeAllViews()
                for (call in calls) {
                    root.addView(TextView(this@LegacyCallActivity).apply {
                        text = LegacyUi.callState(this@LegacyCallActivity, LegacyInCallService.state(call))
                        textSize = 22f
                    })
                    if (call.state == Call.STATE_RINGING) root.addView(Button(this@LegacyCallActivity).apply {
                        setText(R.string.legacy_answer); setOnClickListener { runCatching { LegacyInCallService.answer(call) } }
                    })
                    root.addView(Button(this@LegacyCallActivity).apply {
                        setText(if (call.state == Call.STATE_RINGING) R.string.legacy_decline else R.string.legacy_end)
                        setOnClickListener { runCatching { LegacyInCallService.end(call) } }
                    })
                }
            }
            handler.postDelayed(this, 400)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        setContentView(ScrollView(this).apply { addView(root) })
    }
    override fun onStart() { super.onStart(); rendered = null; handler.post(tick) }
    override fun onStop() { handler.removeCallbacks(tick); super.onStop() }
}
