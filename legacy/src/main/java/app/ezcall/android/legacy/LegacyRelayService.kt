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
import android.telephony.SmsManager
import android.telephony.PhoneNumberUtils
import android.net.Uri
import android.app.Activity
import android.util.Base64
import app.ezcall.android.Wire
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.UUID

/**
 * Single-receiver, temporary, foreground-only consent session. No Internet,
 * privileged APIs, contacts or relayed call audio. A stopped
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
        private const val CONNECTED_STATUS_MS = 15_000L
        private const val IDLE_STATUS_MS = 60_000L
        private var live: LegacyRelayService? = null
        @Volatile internal var localNetwork: LegacyNetworkStatus? = null
            private set
        internal fun nativeChanged() {
            live?.let { service -> runCatching { service.refreshNative() }.onFailure { service.dropPeer() } }
        }
        internal fun smsReceipt(token: String, part: Int, result: Int) {
            live?.receiveSmsReceipt(token, part, result)
        }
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
    private val smsHistory = LegacySmsWindow<JSONObject>(20, 32 * 1024) { it.toString().toByteArray(Charsets.UTF_8).size + 256 }
    private var callId: String? = null
    private var callDate = 0L
    private var callAddress = ""
    private var callState = ""
    private val commands = LegacyCommandLedger()
    private data class Outgoing(val id: String, val token: String, val receipts: IntArray, val callbacks: List<PendingIntent>)
    private var outgoing: Outgoing? = null
    private var dialId: String? = null
    private var lastDialAt = -30_000L
    private var lastStatus: String? = null
    private var cellularSignal: Int? = null
    private var signalListening = false
    private val signalListener = object : android.telephony.PhoneStateListener() {
        override fun onSignalStrengthsChanged(signalStrength: android.telephony.SignalStrength?) {
            cellularSignal = if (signalStrength == null) null else runCatching { signalStrength.level }.getOrNull()?.takeIf { it in 0..4 }
        }
    }
    private var nativeCall: android.telecom.Call? = null
    private var nativeControl = false
    private var lastCapabilities: String? = null
    private var endedWhileOffline: JSONObject? = null
    private var lastPublishedCall: JSONObject? = null
    private val statusTick = object : Runnable {
        override fun run() {
            if (closing) return
            runCatching {
                refreshNative()
                localNetwork = LegacyNetworkStatus.read(this@LegacyRelayService)
                if (authenticated) { sendCapabilities(); publishStatus() }
            }.onFailure { dropPeer() }
            main.removeCallbacks(this)
            if (!closing) main.postDelayed(this, if (authenticated) CONNECTED_STATUS_MS else IDLE_STATUS_MS)
        }
    }
    private val dialExpiry = Runnable {
        dialId?.let { id ->
            dialId = null
            if (authenticated) runCatching { callError(id, "Android could not confirm call. Check handset.") }.onFailure { dropPeer() }
        }
    }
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
        live = this
        startForeground(1, notification())
        smsAllowed = intent.getBooleanExtra("sms", false) && permitted(Manifest.permission.RECEIVE_SMS)
        callsAllowed = intent.getBooleanExtra("calls", false) && permitted(Manifest.permission.READ_PHONE_STATE)
        snapshot = Snapshot(true, "Starting Bluetooth…")
        try {
            val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
            val adapter = manager.adapter ?: error("No Bluetooth")
            if (!adapter.isEnabled) { shutdown("Bluetooth is off. Turn it on and start again."); return START_NOT_STICKY }
            if (!adapter.isMultipleAdvertisementSupported) { shutdown("This device does not advertise BLE peripheral support."); return START_NOT_STICKY }
            advertiser = adapter.bluetoothLeAdvertiser ?: error("No BLE advertising")
            secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
            pendingQr = "xcall:v1:" + Base64.encodeToString(secret, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            enrollmentUntil = SystemClock.elapsedRealtime() + ENROLL_MS
            gatt = manager.openGattServer(this, callbacks)
            if (gatt == null) { shutdown("Could not open Bluetooth GATT server."); return START_NOT_STICKY }
            val service = BluetoothGattService(Wire.service, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            val rx = BluetoothGattCharacteristic(Wire.receive, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE)
            tx = BluetoothGattCharacteristic(Wire.transmit, BluetoothGattCharacteristic.PROPERTY_INDICATE, 0)
            tx.addDescriptor(BluetoothGattDescriptor(Wire.cccd, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
            service.addCharacteristic(rx)
            service.addCharacteristic(tx)
            check(gatt?.addService(service) == true)
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                if (smsAllowed) addAction(Telephony.Sms.Intents.SMS_RECEIVED_ACTION)
                if (callsAllowed) addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            }
            registerReceiver(events, filter); registered = true
            if (callsAllowed) runCatching {
                (getSystemService(TELEPHONY_SERVICE) as TelephonyManager).listen(signalListener, android.telephony.PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
                signalListening = true
            }
            main.postDelayed(enrollmentExpiry, ENROLL_MS)
            main.post(statusTick)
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

    private var compactAdvertising = false
    private val ads = object : AdvertiseCallback() {
        override fun onStartSuccess(settings: AdvertiseSettings?) {
            main.post { if (!closing) snapshot = Snapshot(true, "Scan QR on iPhone within two minutes", pendingQr) }
        }
        override fun onStartFailure(code: Int) { main.post {
            if (!closing && code == ADVERTISE_FAILED_DATA_TOO_LARGE && !compactAdvertising) {
                compactAdvertising = true
                runCatching { startAdvertising() }.onFailure { shutdown("BLE advertising unavailable") }
            } else if (!closing) shutdown("BLE advertising failed ($code).")
        } }
    }
    private fun startAdvertising() {
        val uuid = ParcelUuid(Wire.service)
        val response = AdvertiseData.Builder().apply {
            if (!compactAdvertising) addServiceData(uuid, "EZ".toByteArray(Charsets.US_ASCII))
        }.build()
        checkNotNull(advertiser).startAdvertising(
            AdvertiseSettings.Builder().setConnectable(true).setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).build(),
            AdvertiseData.Builder().addServiceUuid(uuid).build(), response, ads)
    }
    private val callbacks = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            main.post {
                if (closing) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) { shutdown("Bluetooth service failed"); return@post }
                runCatching {
                    startAdvertising()
                }.onFailure { shutdown("BLE advertising unavailable") }
            }
        }
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            main.post {
                if (closing) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (peer == device) return@post
                    if (peer != null || (!paired && SystemClock.elapsedRealtime() >= enrollmentUntil)) {
                        gatt?.cancelConnection(device); return@post
                    }
                    peer = device
                    resetLink()
                    main.postDelayed(handshakeExpiry, HANDSHAKE_MS)
                } else if (peer == device) {
                    peer = null
                    resetLink()
                    main.removeCallbacks(statusTick)
                    main.postDelayed(statusTick, IDLE_STATUS_MS)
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
            main.removeCallbacks(statusTick)
            main.post(statusTick)
            send(JSONObject().put("type", "ready"))
            refreshNative()
            sendCapabilities()
            endedWhileOffline?.let { send(it); endedWhileOffline = null }
            if (callId != null && callState.isNotEmpty()) callEvent(callState)
            publishStatus(force = true)
            return
        }
        val id = message.optString("id")
        when (message.optString("type")) {
            "ping" -> if (validId(id)) send(JSONObject().put("type", "pong").put("id", id))
            "sync" -> if (validId(id)) {
                send(JSONObject().put("type", "sync_begin").put("id", id))
                if (smsAllowed && permitted(Manifest.permission.RECEIVE_SMS)) {
                    for (sms in smsHistory.snapshot()) send(JSONObject().put("type", "sms_batch").put("id", id).put("items", JSONArray().put(sms)))
                }
                send(JSONObject().put("type", "sync_end").put("id", id))
            }
            "sms_send" -> if (validId(id)) sendSms(id, message)
            "sms_status" -> if (validId(id)) sendSmsStatus(id)
            "call_dial" -> if (validId(id)) dial(id, message)
            "call_answer", "call_end" -> {
                val target = message.optString("call").ifEmpty { id }
                if (validId(target)) controlNative(target, message.optString("type") == "call_answer")
            }
            "network_set" -> if (validId(id)) send(JSONObject().put("type", "network_result").put("id", id).put("ok", false))
        }
    }
    private fun publishStatus(force: Boolean = false) {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val packet = JSONObject().put("type", "sender_status").put("network_allowed", false)
        if (level >= 0 && scale > 0) packet.put("battery", (level * 100 / scale).coerceIn(0, 100))
        if (callsAllowed && permitted(Manifest.permission.READ_PHONE_STATE)) cellularSignal?.let { packet.put("cellular_signal", it) }
        // EZcall exposes network switches only when control is supported. Never advertise write access here.
        packet.put("network_ready", false).put("wifi_tools", false)
        val signature = packet.toString()
        if (force || signature != lastStatus) { send(packet); lastStatus = signature }
    }
    private fun validId(id: String) = id.length == 36 && runCatching { UUID.fromString(id).toString().equals(id, true) }.getOrDefault(false)
    private fun canControl() = callsAllowed && permitted(Manifest.permission.READ_PHONE_STATE) && LegacyInCallService.roleHeld(this)
    private fun refreshNative() {
        val enabled = canControl()
        if (nativeControl != enabled) {
            nativeControl = enabled
            if (!enabled && nativeCall != null) clearCall()
            if (authenticated) sendCapabilities()
        }
        if (!enabled) { nativeCall = null; return }
        val calls = LegacyInCallService.entries.keys.filter { LegacyInCallService.shareable(this, it) && LegacyInCallService.state(it) != null }
        val next = nativeCall?.takeIf { it in calls } ?: calls.singleOrNull()
        if (next !== nativeCall && callId != null) clearCall()
        nativeCall = next
        if (next == null) return
        val state = LegacyInCallService.state(next) ?: return
        if (callId == null) {
            val number = next.details.handle?.schemeSpecificPart.orEmpty()
            val match = dialId != null && state != "ringing" && PhoneNumberUtils.compare(number, callAddress)
            callId = if (match) dialId else LegacyInCallService.entries[next]
            if (match) { dialId = null; main.removeCallbacks(dialExpiry) }
            callAddress = if (match) number else ""
            callDate = System.currentTimeMillis()
        }
        if (callId != null && callState != state) callEvent(state)
    }
    private fun controlNative(id: String, answer: Boolean) {
        val call = nativeCall
        if (!canControl() || id != callId || call == null || call !in LegacyInCallService.entries || !LegacyInCallService.shareable(this, call) ||
            (answer && call.state != android.telecom.Call.STATE_RINGING) || LegacyInCallService.state(call) == null) {
            callError(id, "Call control unavailable. Use Android handset."); return
        }
        if (runCatching { if (answer) LegacyInCallService.answer(call) else LegacyInCallService.end(call) }.isFailure)
            callError(id, "Android could not control call.")
    }
    private fun sendCapabilities() {
        val packet = JSONObject().put("type", "capabilities").put("control", canControl()).put("dial", callsAllowed && permitted(Manifest.permission.CALL_PHONE) && permitted(Manifest.permission.READ_PHONE_STATE))
            .put("end_call", canControl()).put("audio", "none").put("texts", smsAllowed && permitted(Manifest.permission.RECEIVE_SMS))
            .put("contacts", false).put("send_sms", smsAllowed && permitted(Manifest.permission.SEND_SMS))
            .put("sms_status", true).put("call_history", false).put("active_call_id", callId.orEmpty())
        val signature = packet.toString()
        if (signature != lastCapabilities) { send(packet); lastCapabilities = signature }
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
        lastStatus = null; lastCapabilities = null
        // Keep observed handset call and command receipts across BLE reconnects.
    }
    private fun dropPeer() {
        val device = peer
        peer = null
        resetLink()
        if (device != null) runCatching { gatt?.cancelConnection(device) }
        if (!closing) {
            main.removeCallbacks(statusTick)
            main.postDelayed(statusTick, IDLE_STATUS_MS)
            snapshot = Snapshot(true, if (paired) "Waiting for paired iPhone" else "Scan QR on iPhone", pendingQr)
        }
    }
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (closing || !started) return
            runCatching {
                when (intent.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                            // Revoke rather than retain a stale GATT server or silently restart sharing.
                            shutdown("Bluetooth turned off. Start a new relay to pair again.")
                        }
                    }
                    Telephony.Sms.Intents.SMS_RECEIVED_ACTION -> if (paired && smsAllowed && permitted(Manifest.permission.RECEIVE_SMS)) {
                        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                        if (parts.isEmpty()) return@runCatching
                        val address = parts.first().originatingAddress ?: return@runCatching
                        if (parts.any { it.originatingAddress != address }) return@runCatching
                        val body = parts.joinToString("") { it.messageBody ?: "" }
                        if (address.toByteArray().size > 256 || body.isEmpty() || body.toByteArray().size > 4096) return@runCatching
                        val row = JSONObject().put("id", UUID.randomUUID().toString()).put("address", address)
                            .put("body", body).put("date", parts.first().timestampMillis).put("direction", "in")
                        smsHistory.add(row)
                        if (authenticated) send(JSONObject(row.toString()).put("type", "sms"))
                    }
                    TelephonyManager.ACTION_PHONE_STATE_CHANGED -> if (callsAllowed && permitted(Manifest.permission.READ_PHONE_STATE)) {
                        if (canControl()) { refreshNative(); return@runCatching }
                        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                        if (state == TelephonyManager.EXTRA_STATE_RINGING && callId == null) {
                            val pending = dialId
                            dialId = null; main.removeCallbacks(dialExpiry)
                            if (pending != null && authenticated) callError(pending, "Incoming call interrupted dialing.")
                            callId = UUID.randomUUID().toString(); callDate = System.currentTimeMillis(); callAddress = ""
                            callEvent("ringing")
                        } else if (state == TelephonyManager.EXTRA_STATE_OFFHOOK) {
                            if (callId == null) {
                                callId = dialId ?: UUID.randomUUID().toString()
                                callDate = System.currentTimeMillis()
                                if (dialId == null) callAddress = ""
                            }
                            dialId = null; main.removeCallbacks(dialExpiry)
                            callEvent("active")
                        } else if (state == TelephonyManager.EXTRA_STATE_IDLE && callId != null) {
                            clearCall()
                        }
                    }
                }
            }.onFailure { dropPeer() }
        }
    }
    private fun clearCall() {
        val ended = callId
        val address = callAddress
        callId = null; callState = ""; callAddress = ""; nativeCall = null
        // Only replay an ending for a call that was previously published to this receiver.
        val published = lastPublishedCall
        lastPublishedCall = null
        if (ended == null || published?.optString("id") != ended) return
        val packet = JSONObject().put("type", "call").put("id", ended)
            .put("address", address).put("date", callDate).put("state", "ended").put("call_control", false)
        endedWhileOffline = packet
        if (authenticated) { send(packet); endedWhileOffline = null }
    }
    private fun callEvent(state: String) {
        callState = state
        if (!authenticated) return
        val packet = JSONObject().put("type", "call").put("id", checkNotNull(callId))
            .put("address", callAddress).put("date", callDate).put("state", state).put("call_control", canControl() && nativeCall != null)
        send(packet)
        lastPublishedCall = packet
    }
    private fun callError(id: String, message: String) =
        send(JSONObject().put("type", "call_error").put("id", id).put("message", message))
    private fun dial(id: String, request: JSONObject) {
        if (!commands.reserve("call", id)) { callError(id, "Duplicate or session limit."); return }
        val number = LegacyCommandLedger.number(request.opt("address") as? String)
        val now = SystemClock.elapsedRealtime()
        if (!callsAllowed || !permitted(Manifest.permission.CALL_PHONE) ||
            !permitted(Manifest.permission.READ_PHONE_STATE) || number == null ||
            request.has("sim") && !request.isNull("sim") ||
            callId != null || dialId != null || now - lastDialAt < 5000) {
            callError(id, "Dial unavailable. Check Android permissions, SIM and call state."); return
        }
        // Match EZcall emergency exclusion; fail closed if the platform check fails.
        if (runCatching { PhoneNumberUtils.isLocalEmergencyNumber(this, number) }.getOrDefault(true)) {
            callError(id, "Emergency calls must be made on the handset."); return
        }
        val telephony = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        if (runCatching { telephony.callState }.getOrNull() != TelephonyManager.CALL_STATE_IDLE) {
            callError(id, "Android is busy."); return
        }
        dialId = id; callAddress = number; lastDialAt = now
        // ACTION_CALL is the public API on API 23–25. No hidden APIs or emergency/USSD codes.
        if (runCatching { startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) {
            dialId = null; callAddress = ""; callError(id, "Android could not start call."); return
        }
        main.postDelayed(dialExpiry, 20_000L)
    }
    private fun smsResult(id: String, sent: Boolean, message: String) {
        commands.finish(id, sent, message)
        if (authenticated) runCatching {
            send(JSONObject().put("type", "sms_result").put("id", id).put("sent", sent).put("message", message))
        }.onFailure { dropPeer() }
    }
    private fun sendSmsStatus(id: String) {
        val result = commands.result(id)
        if (result != null) {
            send(JSONObject().put("type", "sms_result").put("id", id).put("sent", result.sent).put("message", result.message))
        } else send(JSONObject().put("type", "sms_status").put("id", id)
            .put("state", if (outgoing?.id == id) "pending" else "unknown"))
    }
    @Suppress("DEPRECATION")
    private fun sendSms(id: String, request: JSONObject) {
        if (commands.seen("sms", id)) { sendSmsStatus(id); return }
        if (!commands.reserve("sms", id)) {
            send(JSONObject().put("type", "sms_result").put("id", id).put("sent", false)
                .put("message", "Session command limit. Restart relay.")); return
        }
        val number = LegacyCommandLedger.number(request.opt("address") as? String)
        val body = request.opt("body") as? String
        if (!smsAllowed || !permitted(Manifest.permission.SEND_SMS) || number == null ||
            !LegacyCommandLedger.validBody(body) || outgoing != null ||
            request.has("sim") && !request.isNull("sim")) {
            smsResult(id, false, "SMS unavailable. Check permissions, default SIM, number or message."); return
        }
        val manager = SmsManager.getDefault()
        val parts = runCatching { manager.divideMessage(body!!) }.getOrNull()
        if (parts == null || parts.size !in 1..8) {
            smsResult(id, false, "SMS too long."); return
        }
        val token = UUID.randomUUID().toString()
        val callbacks = parts.indices.map { index ->
            val intent = Intent(this, LegacySmsReceiptReceiver::class.java)
                .setData(Uri.parse("kiancall-sms://receipt/$token/$index"))
                .putExtra("token", token).putExtra("part", index)
            PendingIntent.getBroadcast(this, index, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
        }
        val sending = Outgoing(id, token, IntArray(parts.size) { Int.MIN_VALUE }, callbacks)
        outgoing = sending
        if (runCatching { manager.sendMultipartTextMessage(number, null, parts, ArrayList(callbacks), null) }.isFailure) {
            finishOutgoing(sending, false, "Android could not confirm SMS. Check handset before retrying."); return
        }
        main.postDelayed({
            if (outgoing === sending) finishOutgoing(sending, false, "SMS outcome unknown. Check handset before retrying.")
        }, 30_000L)
    }
    private fun receiveSmsReceipt(token: String, part: Int, result: Int) {
        val sending = outgoing ?: return
        if (sending.token != token || part !in sending.receipts.indices || sending.receipts[part] != Int.MIN_VALUE) return
        sending.receipts[part] = result
        if (sending.receipts.any { it == Int.MIN_VALUE }) return
        val success = sending.receipts.all { it == Activity.RESULT_OK }
        finishOutgoing(sending, success, if (success) "Sent from Android" else "SMS not fully confirmed. Check handset before retrying.")
    }
    private fun finishOutgoing(sending: Outgoing, success: Boolean, message: String) {
        if (outgoing !== sending) return
        outgoing = null
        sending.callbacks.forEach { it.cancel() }
        smsResult(sending.id, success, message)
    }
    private fun shutdown(status: String) {
        if (closing) return
        closing = true
        cleanup()
        snapshot = Snapshot(false, status)
        stopForeground(true); stopSelf()
    }
    private fun cleanup() {
        main.removeCallbacksAndMessages(null)
        if (signalListening) {
            runCatching { (getSystemService(TELEPHONY_SERVICE) as TelephonyManager).listen(signalListener, android.telephony.PhoneStateListener.LISTEN_NONE) }
            signalListening = false
        }
        cellularSignal = null; localNetwork = null
        if (registered) { runCatching { unregisterReceiver(events) }; registered = false }
        dropPeer()
        runCatching { advertiser?.stopAdvertising(ads) }
        runCatching { gatt?.close() }
        gatt = null; advertiser = null
        secret?.fill(0); secret = null; pendingQr = null; smsHistory.clear()
        outgoing?.callbacks?.forEach { it.cancel() }; outgoing = null
        commands.clear(); dialId = null; callId = null; callAddress = ""; callState = ""
        nativeCall = null; lastPublishedCall = null; endedWhileOffline = null
        if (live === this) live = null
    }
    override fun onDestroy() {
        closing = true
        cleanup()
        if (snapshot.running) snapshot = Snapshot(false, "Relay stopped")
        super.onDestroy()
    }
}
