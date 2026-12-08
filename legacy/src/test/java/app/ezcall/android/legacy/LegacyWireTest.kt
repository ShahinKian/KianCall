package app.ezcall.android.legacy

import app.ezcall.android.Wire
import org.junit.Assert.*
import org.junit.Test

class LegacyWireTest {
    @Test fun encryptedHandshakeAndReplay() {
        val key = ByteArray(32) { 7 }
        val central = Wire.CentralHello()
        val (reply, sender) = Wire.makeHello(key, central.request)
        val receiver = central.accept(key, reply)
        val packet = receiver.seal("""{"type":"ready","rekey":"1"}""".toByteArray())
        assertArrayEquals("""{"type":"ready","rekey":"1"}""".toByteArray(), sender.open(packet))
        assertTrue(runCatching { sender.open(packet) }.isFailure)
        assertArrayEquals(sender.next, receiver.next)
    }
    @Test fun rejectsWrongSecretAndModifiedPacket() {
        val central = Wire.CentralHello()
        val (reply, sender) = Wire.makeHello(ByteArray(32) { 1 }, central.request)
        assertTrue(runCatching { central.accept(ByteArray(32) { 2 }, reply) }.isFailure)
        val receiver = central.accept(ByteArray(32) { 1 }, reply)
        val packet = sender.seal("test".toByteArray())
        packet[packet.lastIndex] = (packet.last().toInt() xor 1).toByte()
        assertTrue(runCatching { receiver.open(packet) }.isFailure)
    }
}
