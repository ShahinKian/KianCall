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
    private var rendered: String? = null
    private var renderedStatus: String? = null
    private var renderedRunning: Boolean? = null
    private val tick = object : Runnable {
        override fun run() {
            val current = LegacyRelayService.snapshot
            if (renderedStatus != current.status) {
                renderedStatus = current.status
                status.text = current.status
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastNetworkRead >= 5_000L) {
                lastNetworkRead = now
                val state = LegacyRelayService.localNetwork ?: LegacyNetworkStatus.read(this@LegacyActivity)
                val wifi = when (state.wifi) { true -> "On"; false -> "Off"; null -> "Unknown" }
                val internet = when (state.validated) { true -> "Validated"; false -> "Not validated"; null -> "Unknown" }
                networkStatus.text = "Wi-Fi radio: $wifi\nUpstream: ${state.transport}\nInternet: $internet\nHotspot: check system settings"
            }
            if (renderedRunning != current.running) {
                renderedRunning = current.running
                start.isEnabled = !current.running && Build.VERSION.SDK_INT in 23..25
                sms.isEnabled = start.isEnabled
                calls.isEnabled = start.isEnabled
            }
            if (rendered != current.qr) {
                rendered = current.qr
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
        root.addView(TextView(this).apply { text = "KianCall Sender Legacy"; textSize = 24f })
        root.addView(TextView(this).apply {
            text = "Android 6–7. Nearby iPhone, no cloud. Pairing enables SMS and dialing without per-command prompts. Call audio stays on Android. Stop revokes access. SMS and calls may incur carrier charges."
        })
        sms = CheckBox(this).apply { text = "Allow receiving and sending SMS from paired iPhone"; isChecked = true }
        calls = CheckBox(this).apply { text = "Allow call alerts and dialing from paired iPhone"; isChecked = true }
        root.addView(sms)
        root.addView(calls)
        start = Button(this).apply { text = "Start visible relay and show pairing QR"; setOnClickListener { requestStart() } }
        root.addView(start)
        root.addView(Button(this).apply {
            text = "Stop relay / revoke pairing"
            setOnClickListener { stopService(Intent(this@LegacyActivity, LegacyRelayService::class.java)) }
        })
        root.addView(Button(this).apply {
            text = "Open system hotspot settings"
            setOnClickListener {
                runCatching { startActivity(Intent("android.settings.TETHER_SETTINGS")) }
                    .onFailure { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
            }
        })
        root.addView(Button(this).apply {
            text = "Open mobile data settings"
            setOnClickListener {
                runCatching { startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) }
                    .onFailure { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
            }
        })
        networkStatus = TextView(this)
        root.addView(networkStatus)
        root.addView(TextView(this).apply {
            text = "Internet: enable mobile data and the system hotspot on Android, then join its Wi-Fi on iPhone. Bluetooth stays connected for relay commands. Automatic hotspot switching is not supported on this version."
        })
        root.addView(Button(this).apply {
            text = "Enable full call control (default phone app)"
            setOnClickListener {
                val telecom = getSystemService(TELECOM_SERVICE) as android.telecom.TelecomManager
                if (telecom.defaultDialerPackage == packageName) {
                    Toast.makeText(this@LegacyActivity, "KianCall is already the default phone app.", Toast.LENGTH_SHORT).show()
                } else runCatching { startActivity(Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)) }
                    .onFailure { Toast.makeText(this@LegacyActivity, "Default phone selection unavailable.", Toast.LENGTH_LONG).show() }
            }
        })
        status = TextView(this)
        root.addView(status)
        qr = ImageView(this).apply { adjustViewBounds = true; contentDescription = "Temporary private pairing QR" }
        root.addView(qr)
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
        else if (code == 100) Toast.makeText(this, "Sharing not started. Permission declined.", Toast.LENGTH_LONG).show()
    }
    private fun launch() {
        startService(Intent(this, LegacyRelayService::class.java)
            .putExtra("sms", sms.isChecked).putExtra("calls", calls.isChecked))
    }
    override fun onStart() { super.onStart(); handler.post(tick) }
    override fun onStop() { handler.removeCallbacks(tick); super.onStop() }
}
