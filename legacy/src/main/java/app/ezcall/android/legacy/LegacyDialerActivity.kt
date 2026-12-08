package app.ezcall.android.legacy

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.text.InputType
import android.widget.*

/** Local phone entry remains available independently of BLE. */
class LegacyDialerActivity : Activity() {
    private lateinit var number: EditText
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        number = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_PHONE
            setHint(R.string.legacy_number)
            textDirection = android.view.View.TEXT_DIRECTION_LTR
            setText(intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty())
        }
        root.addView(number)
        root.addView(LegacyUi.button(this, R.string.legacy_dial, true) { dial() })
        setContentView(root)
    }
    private fun dial() {
        val address = number.text.toString().trim()
        if (address.isEmpty() || address.length > 80) return
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 12); return
        }
        runCatching { (getSystemService(TELECOM_SERVICE) as TelecomManager)
            .placeCall(Uri.fromParts("tel", address, null), Bundle()) }
            .onFailure { Toast.makeText(this, R.string.legacy_dial_error, Toast.LENGTH_LONG).show() }
    }
}
