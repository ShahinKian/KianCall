package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class KianSecurityTest {
    @Test fun wrongPairingSecretRejected() {
        val secret = ByteArray(32) { 1 }
        val central = Wire.CentralHello()
        val (reply, _) = Wire.makeHello(secret, central.request)
        assertTrue(runCatching { central.accept(ByteArray(32) { 2 }, reply) }.isFailure)
    }

    @Test fun modifiedFrameAndReplayRejected() {
        val secret = ByteArray(32) { 3 }
        val central = Wire.CentralHello()
        val (reply, sender) = Wire.makeHello(secret, central.request)
        val receiver = central.accept(secret, reply)
        val packet = sender.seal("synthetic message".toByteArray())
        val changed = packet.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        assertTrue(runCatching { receiver.open(changed) }.isFailure)
        assertArrayEquals("synthetic message".toByteArray(), receiver.open(packet))
        assertTrue(runCatching { receiver.open(packet) }.isFailure)
    }

    @Test fun audioReplayAndTamperingRejected() {
        val key = ByteArray(32) { 4 }
        val sender = Wire.AudioSeal(key, 1, 2)
        val receiver = Wire.AudioSeal(key, 2, 1)
        val packet = sender.seal(byteArrayOf(1, 2, 3))
        val changed = packet.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        assertNull(receiver.open(changed))
        assertArrayEquals(byteArrayOf(1, 2, 3), receiver.open(packet))
        assertNull(receiver.open(packet))
    }
}
