package app.ezcall.android.legacy

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.widget.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

class LegacyActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var networkStatus: TextView
    private var lastNetworkRead = -15_000L
    private lateinit var qr: ImageView
    private lateinit var sms: CheckBox
    private lateinit var calls: CheckBox
    private lateinit var start: Button
    private var rendered: String? = ""
    private var renderedStatus: String? = null
    private var renderedRunning: Boolean? = null
    private val tick = object : Runnable {
        override fun run() {
            val current = LegacyRelayService.snapshot
            if (renderedStatus != current.status) {
                renderedStatus = current.status
                status.text = LegacyUi.stateText(this@LegacyActivity, current.status)
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastNetworkRead >= 5_000L) {
                lastNetworkRead = now
                val state = LegacyRelayService.localNetwork ?: LegacyNetworkStatus.read(this@LegacyActivity)
                val wifi = getString(when (state.wifi) { true -> R.string.legacy_on; false -> R.string.legacy_off; null -> R.string.legacy_unknown })
                val internet = getString(when (state.validated) { true -> R.string.legacy_validated; false -> R.string.legacy_not_validated; null -> R.string.legacy_unknown })
                val upstream = getString(when (state.transport) {
                    "cellular" -> R.string.legacy_cellular; "wifi" -> R.string.legacy_wifi
                    "vpn" -> R.string.legacy_vpn; "ethernet" -> R.string.legacy_ethernet
                    "other" -> R.string.legacy_other; else -> R.string.legacy_unknown
                })
                networkStatus.text = getString(R.string.legacy_net_format, wifi, upstream, internet)
            }
            if (renderedRunning != current.running) {
                renderedRunning = current.running
                start.isEnabled = !current.running && Build.VERSION.SDK_INT in 23..25
                sms.isEnabled = start.isEnabled
                calls.isEnabled = start.isEnabled
            }
            if (rendered != current.qr) {
                rendered = current.qr
                qr.visibility = if (current.qr == null) android.view.View.GONE else android.view.View.VISIBLE
                qr.setImageBitmap(current.qr?.let { code ->
                    val matrix = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 400, 400)
                    Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply {
                        val pixels = IntArray(400 * 400) { i -> if (matrix[i % 400, i / 400]) Color.BLACK else Color.WHITE }
                        setPixels(pixels, 0, 400, 0, 0, 400, 400)
                    }
                })
            }
            handler.postDelayed(this, if (current.qr != null) 500L else 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.kiancall_icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.legacy_app_name)
        }, LinearLayout.LayoutParams(LegacyUi.dp(this, 76), LegacyUi.dp(this, 76)))
        root.addView(LegacyUi.label(this, R.string.legacy_app_name, 27f, true))
        root.addView(LegacyUi.label(this, R.string.kian_device_info).apply {
            text = getString(R.string.kian_device_info, Build.VERSION.RELEASE, Build.VERSION.SDK_INT)
        })
        if (Build.VERSION.SDK_INT !in 23..25) root.addView(LegacyUi.label(this, R.string.kian_wrong_version, 15f, true))
        root.addView(LegacyUi.label(this, R.string.legacy_subtitle, 12f, true))
        root.addView(LegacyUi.label(this, R.string.legacy_intro))
        val connection = LegacyUi.card(this, R.string.legacy_connection)
        status = LegacyUi.label(this, R.string.legacy_stopped, 17f, true)
        connection.addView(status)
        qr = ImageView(this).apply {
            adjustViewBounds = true
            contentDescription = getString(R.string.legacy_qr)
            visibility = android.view.View.GONE
        }
        connection.addView(qr, LinearLayout.LayoutParams(-1, LegacyUi.dp(this, 240)))
        connection.addView(LegacyUi.button(this, R.string.kian_bluetooth_settings) {
            runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                .onFailure { Toast.makeText(this, R.string.legacy_unavailable, Toast.LENGTH_LONG).show() }
        })
        root.addView(connection)
        val sharing = LegacyUi.card(this, R.string.legacy_permissions)
        sms = CheckBox(this).apply { setText(R.string.legacy_sms); isChecked = savedInstanceState?.getBoolean("sms", true) ?: true }
        calls = CheckBox(this).apply { setText(R.string.legacy_calls); isChecked = savedInstanceState?.getBoolean("calls", true) ?: true }
        sharing.addView(sms)
        sharing.addView(calls)
        start = LegacyUi.button(this, R.string.legacy_start, true) { requestStart() }
        sharing.addView(start)
        sharing.addView(LegacyUi.button(this, R.string.legacy_stop) {
            stopService(Intent(this@LegacyActivity, LegacyRelayService::class.java))
        })
        root.addView(sharing)
        val internet = LegacyUi.card(this, R.string.legacy_internet)
        networkStatus = TextView(this).apply { textSize = 15f; setTextColor(LegacyUi.navy) }
        internet.addView(networkStatus)
        internet.addView(LegacyUi.label(this, R.string.legacy_net_hint))
        internet.addView(LegacyUi.button(this, R.string.legacy_hotspot) {
            runCatching { startActivity(Intent("android.settings.TETHER_SETTINGS")) }
                .onFailure { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
        })
        internet.addView(LegacyUi.button(this, R.string.legacy_data) {
            runCatching { startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) }
                .onFailure { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
        })
        root.addView(internet)
        val phone = LegacyUi.card(this, R.string.legacy_phone)
        phone.addView(LegacyUi.button(this, R.string.legacy_default_phone) {
            val telecom = getSystemService(TELECOM_SERVICE) as android.telecom.TelecomManager
            if (telecom.defaultDialerPackage == packageName) {
                Toast.makeText(this, R.string.legacy_already, Toast.LENGTH_SHORT).show()
            } else runCatching { startActivity(Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)) }
                .onFailure { Toast.makeText(this, R.string.legacy_unavailable, Toast.LENGTH_LONG).show() }
        })
        phone.addView(LegacyUi.button(this, R.string.legacy_dial) {
            startActivity(Intent(this, LegacyDialerActivity::class.java))
        })
        root.addView(phone)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun requestStart() {
        if (Build.VERSION.SDK_INT !in 23..25 || LegacyRelayService.snapshot.running) return
        val required = mutableListOf<String>()
        if (sms.isChecked) {
            required.add(Manifest.permission.RECEIVE_SMS)
            required.add(Manifest.permission.SEND_SMS)
        }
        if (calls.isChecked) {
            required.add(Manifest.permission.READ_PHONE_STATE)
            required.add(Manifest.permission.CALL_PHONE)
        }
        val missing = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 100) else launch()
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 100 && results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) requestStart()
        else if (code == 100) Toast.makeText(this, R.string.legacy_denied, Toast.LENGTH_LONG).show()
    }
    private fun launch() {
        startService(Intent(this, LegacyRelayService::class.java)
            .putExtra("sms", sms.isChecked).putExtra("calls", calls.isChecked))
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("sms", sms.isChecked); outState.putBoolean("calls", calls.isChecked)
        super.onSaveInstanceState(outState)
    }
    override fun onStart() { super.onStart(); handler.post(tick) }
    override fun onStop() { handler.removeCallbacks(tick); super.onStop() }
}
