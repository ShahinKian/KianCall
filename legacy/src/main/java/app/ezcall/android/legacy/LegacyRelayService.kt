package app.ezcall.android.legacy

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Telephony
import android.telephony.TelephonyManager
import android.util.Base64
import app.ezcall.android.Wire
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.UUID

/**
 * Single-receiver, temporary, foreground-only consent session. No Internet,
 * privileged APIs, SMS sending, contacts, call control or audio. A stopped
 * process forgets the pairing; the iPhone must forget it before enrolling again.
 */
class LegacyRelayService : Service() {
    data class Snapshot(val running: Boolean, val status: String, val qr: String? = null)
    companion object {
        @Volatile var snapshot = Snapshot(false, "Relay stopped")
            private set
        private const val STOP = "com.kiancall.sender.legacy.STOP"
        private const val ENROLL_MS = 120_000L
        private const val HANDSHAKE_MS = 16_000L
        private const val QUEUE_LIMIT = 128 * 1024
    }

    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var peer: BluetoothDevice? = null
    private var secret: ByteArray? = null
    private var session: Wire.Session? = null
    private var reader = Wire.Reader()
    private var paired = false
    private var subscribed = false
    private var authenticated = false
    private var started = false
    private var closing = false
    private var smsAllowed = false
    private var callsAllowed = false
    private var registered = false
    private var mtuPayload = 20
    private var enrollmentUntil = 0L
    private var pendingQr: String? = null
    private var inflight = false
    private val pending = ArrayDeque<ByteArray>()
    private var queuedBytes = 0
    private val smsHistory = ArrayDeque<JSONObject>()
    private var callId: String? = null
    private var callDate = 0L
    private lateinit var tx: BluetoothGattCharacteristic
    private val enrollmentExpiry = Runnable { if (!paired) shutdown("Pairing expired. Start a new relay.") }
    private val handshakeExpiry = Runnable { if (!authenticated) dropPeer() }
    private val indicationExpiry = Runnable { if (inflight) dropPeer() }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { shutdown("Relay stopped"); return START_NOT_STICKY }
        if (started || closing) return START_NOT_STICKY
        if (Build.VERSION.SDK_INT !in 23..25 || intent == null) { stopSelf(); return START_NOT_STICKY }
        started = true
        startForeground(1, notification())
        smsAllowed = intent.getBooleanExtra("sms", false) && permitted(Manifest.permission.RECEIVE_SMS)
        callsAllowed = intent.getBooleanExtra("calls", false) && permitted(Manifest.permission.READ_PHONE_STATE)
        snapshot = Snapshot(true, "Starting Bluetooth…")
        try {
            val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
            val adapter = manager.adapter ?: error("No Bluetooth")
            require(adapter.isEnabled && adapter.isMultipleAdvertisementSupported)
            advertiser = adapter.bluetoothLeAdvertiser ?: error("No BLE advertising")
            secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
            pendingQr = "xcall:v1:" + Base64.encodeToString(secret, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            enrollmentUntil = SystemClock.elapsedRealtime() + ENROLL_MS
            gatt = manager.openGattServer(this, callbacks) ?: error("No GATT server")
            val service = BluetoothGattService(Wire.service, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            val rx = BluetoothGattCharacteristic(Wire.receive, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE)
            tx = BluetoothGattCharacteristic(Wire.transmit, BluetoothGattCharacteristic.PROPERTY_INDICATE, 0)
            tx.addDescriptor(BluetoothGattDescriptor(Wire.cccd, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
            service.addCharacteristic(rx)
            service.addCharacteristic(tx)
            check(gatt?.addService(service) == true)
            val filter = IntentFilter().apply {
                if (smsAllowed) addAction(Telephony.Sms.Intents.SMS_RECEIVED_ACTION)
                if (callsAllowed) addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            }
            if (smsAllowed || callsAllowed) { registerReceiver(events, filter); registered = true }
            main.postDelayed(enrollmentExpiry, ENROLL_MS)
        } catch (_: Exception) { shutdown("BLE peripheral mode is unavailable. Check Bluetooth and device support.") }
        return START_NOT_STICKY
    }
    private fun permitted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, LegacyActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, LegacyRelayService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("KianCall Legacy relay active").setContentText("Tap to manage sharing or stop the relay.")
            .setContentIntent(open).setOngoing(true).setVisibility(Notification.VISIBILITY_SECRET)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop / revoke", stop).build()
    }

    private val ads = object : AdvertiseCallback() {
        override fun onStartSuccess(settings: AdvertiseSettings?) {
            main.post { if (!closing) snapshot = Snapshot(true, "Scan QR on iPhone within two minutes", pendingQr) }
        }
        override fun onStartFailure(code: Int) { main.post { shutdown("BLE advertising failed ($code).") } }
    }
    private val callbacks = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            main.post {
                if (closing) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { shutdown("Bluetooth service failed"); return@post }
                runCatching {
                    val uuid = ParcelUuid(Wire.service)
                    advertiser?.startAdvertising(
                        AdvertiseSettings.Builder().setConnectable(true).setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).build(),
                        AdvertiseData.Builder().addServiceUuid(uuid).build(),
                        AdvertiseData.Builder().addServiceData(uuid, "EZ".toByteArray(Charsets.US_ASCII)).build(), ads)
                }.onFailure { shutdown("BLE advertising unavailable") }
            }
        }
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            main.post {
                if (closing) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (peer != null || (!paired && SystemClock.elapsedRealtime() >= enrollmentUntil)) {
                        gatt?.cancelConnection(device); return@post
                    }
                    peer = device
                    resetLink()
                    main.postDelayed(handshakeExpiry, HANDSHAKE_MS)
                } else if (peer == device) {
                    peer = null
                    resetLink()
                    snapshot = Snapshot(true, if (paired) "Waiting for paired iPhone" else "Scan QR on iPhone", pendingQr)
                }
            }
        }
        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            main.post { if (peer == device) mtuPayload = (mtu - 3).coerceIn(20, 180) }
        }
        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            main.post {
                val ok = device == peer && descriptor.uuid == Wire.cccd && offset == 0
                gatt?.sendResponse(device, requestId, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, offset,
                    if (ok && subscribed) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
            }
        }
        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
                                             preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            val copy = value.copyOf()
            main.post {
                val enable = copy.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                val disable = copy.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
                val ok = device == peer && descriptor.uuid == Wire.cccd && !preparedWrite && offset == 0 && (enable || disable)
                if (ok) subscribed = enable
                if (responseNeeded) gatt?.sendResponse(device, requestId, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, offset, null)
                if (ok && disable && session != null) dropPeer()
            }
        }
        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
                                                 preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            val copy = value.copyOf()
            main.post {
                val ok = device == peer && subscribed && characteristic.uuid == Wire.receive && !preparedWrite && offset == 0 && copy.size in 1..512
                if (responseNeeded) gatt?.sendResponse(device, requestId, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, offset, null)
                if (ok) runCatching { reader.feed(copy, ::handleFrame) }.onFailure { dropPeer() }
            }
        }
        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            main.post {
                if (device != peer || !inflight) return@post
                main.removeCallbacks(indicationExpiry)
                inflight = false
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    runCatching { pump() }.onFailure { dropPeer() }
                } else dropPeer()
            }
        }
    }
    private fun handleFrame(body: ByteArray) {
        if (session == null) {
            check(paired || SystemClock.elapsedRealtime() < enrollmentUntil)
            val key = checkNotNull(secret)
            val (reply, link) = Wire.makeHello(key, body)
            session = link
            enqueue(reply)
            return
        }
        val link = checkNotNull(session)
        val message = JSONObject(Wire.decode(link.open(body)))
        if (!authenticated) {
            require(message.optString("type") == "ready" && message.optString("rekey") == "1")
            val next = link.next.copyOf()
            secret?.fill(0)
            secret = next
            paired = true
            authenticated = true
            pendingQr = null
            main.removeCallbacks(enrollmentExpiry)
            main.removeCallbacks(handshakeExpiry)
            snapshot = Snapshot(true, "Authenticated iPhone connected")
            send(JSONObject().put("type", "ready"))
            sendCapabilities()
            send(JSONObject().put("type", "sender_status").put("network_allowed", false))
            return
        }
        val id = message.optString("id")
        when (message.optString("type")) {
            "ping" -> if (validId(id)) send(JSONObject().put("type", "pong").put("id", id))
            "sync" -> if (validId(id)) {
                send(JSONObject().put("type", "sync_begin").put("id", id))
                if (smsAllowed && permitted(Manifest.permission.RECEIVE_SMS)) {
                    for (sms in smsHistory) send(JSONObject().put("type", "sms_batch").put("id", id).put("items", JSONArray().put(sms)))
                }
                send(JSONObject().put("type", "sync_end").put("id", id))
            }
            // No remote command executes an OS operation in this candidate.
            "sms_send" -> if (validId(id)) send(JSONObject().put("type", "sms_result").put("id", id).put("sent", false).put("message", "unsupported"))
            "call_dial", "call_answer", "call_end" -> if (validId(id)) send(JSONObject().put("type", "call_error").put("id", id).put("message", "unsupported"))
            "network_set" -> if (validId(id)) send(JSONObject().put("type", "network_result").put("id", id).put("ok", false))
        }
    }
    private fun validId(id: String) = id.length == 36 && runCatching { UUID.fromString(id).toString().equals(id, true) }.getOrDefault(false)
    private fun sendCapabilities() {
        send(JSONObject().put("type", "capabilities").put("control", false).put("dial", false)
            .put("end_call", false).put("audio", "none").put("texts", smsAllowed && permitted(Manifest.permission.RECEIVE_SMS))
            .put("contacts", false).put("send_sms", false).put("call_history", false).put("active_call_id", ""))
    }
    private fun send(message: JSONObject) {
        check(authenticated)
        enqueue(checkNotNull(session).seal(message.toString().toByteArray(Charsets.UTF_8)))
    }
    private fun enqueue(body: ByteArray) {
        val bytes = Wire.frame(body)
        check(queuedBytes + bytes.size <= QUEUE_LIMIT)
        var at = 0
        while (at < bytes.size) {
            val end = minOf(at + mtuPayload, bytes.size)
            val part = bytes.copyOfRange(at, end)
            pending.addLast(part); queuedBytes += part.size; at = end
        }
        pump()
    }
    @Suppress("DEPRECATION")
    private fun pump() {
        if (inflight || pending.isEmpty()) return
        val device = checkNotNull(peer)
        val part = pending.removeFirst()
        queuedBytes -= part.size
        tx.value = part
        inflight = true
        check(gatt?.notifyCharacteristicChanged(device, tx, true) == true)
        main.removeCallbacks(indicationExpiry)
        main.postDelayed(indicationExpiry, 10_000L)
    }
    private fun resetLink() {
        main.removeCallbacks(handshakeExpiry)
        main.removeCallbacks(indicationExpiry)
        session?.next?.fill(0)
        session = null; authenticated = false; subscribed = false; inflight = false; mtuPayload = 20
        reader = Wire.Reader(); pending.clear(); queuedBytes = 0
        callId = null
    }
    private fun dropPeer() {
        val device = peer
        peer = null
        resetLink()
        if (device != null) runCatching { gatt?.cancelConnection(device) }
        if (!closing) snapshot = Snapshot(true, if (paired) "Waiting for paired iPhone" else "Scan QR on iPhone", pendingQr)
    }
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!authenticated || closing) return
            runCatching {
                when (intent.action) {
                    Telephony.Sms.Intents.SMS_RECEIVED_ACTION -> if (smsAllowed && permitted(Manifest.permission.RECEIVE_SMS)) {
                        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                        if (parts.isEmpty()) return@runCatching
                        val address = parts.first().originatingAddress ?: return@runCatching
                        if (parts.any { it.originatingAddress != address }) return@runCatching
                        val body = parts.joinToString("") { it.messageBody ?: "" }
                        if (address.toByteArray().size > 256 || body.isEmpty() || body.toByteArray().size > 4096) return@runCatching
                        val row = JSONObject().put("id", UUID.randomUUID().toString()).put("address", address)
                            .put("body", body).put("date", parts.first().timestampMillis).put("direction", "in")
                        if (smsHistory.size >= 20) smsHistory.removeFirst()
                        smsHistory.addLast(row)
                        send(JSONObject(row.toString()).put("type", "sms"))
                    }
                    TelephonyManager.ACTION_PHONE_STATE_CHANGED -> if (callsAllowed && permitted(Manifest.permission.READ_PHONE_STATE)) {
                        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                        if (state == TelephonyManager.EXTRA_STATE_RINGING && callId == null) {
                            callId = UUID.randomUUID().toString(); callDate = System.currentTimeMillis()
                            callEvent("ringing")
                        } else if (state == TelephonyManager.EXTRA_STATE_OFFHOOK && callId != null) callEvent("active")
                        else if (state == TelephonyManager.EXTRA_STATE_IDLE && callId != null) {
                            callEvent("ended"); callId = null
                        }
                    }
                }
            }.onFailure { dropPeer() }
        }
    }
    private fun callEvent(state: String) = send(JSONObject().put("type", "call").put("id", checkNotNull(callId))
        .put("address", "").put("date", callDate).put("state", state).put("call_control", false))
    private fun shutdown(status: String) {
        if (closing) return
        closing = true
        cleanup()
        snapshot = Snapshot(false, status)
        stopForeground(true); stopSelf()
    }
    private fun cleanup() {
        main.removeCallbacksAndMessages(null)
        if (registered) { runCatching { unregisterReceiver(events) }; registered = false }
        dropPeer()
        runCatching { advertiser?.stopAdvertising(ads) }
        runCatching { gatt?.close() }
        gatt = null; advertiser = null
        secret?.fill(0); secret = null; pendingQr = null; smsHistory.clear()
    }
    override fun onDestroy() {
        closing = true
        cleanup()
        if (snapshot.running) snapshot = Snapshot(false, "Relay stopped")
        super.onDestroy()
    }
}
