package app.ezcall.android
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class DirectPcmResamplerTest {
    private fun tone(rate: Int, hz: Int) = ByteArray(rate * 2).also { b ->
        repeat(rate) { i ->
            val v = (10000 * sin(2 * PI * hz * i / rate)).roundToInt()
            b[2*i] = v.toByte()
            b[2*i+1] = (v shr 8).toByte()
        }
    }
    private fun rms(b: ByteArray, skip: Int) = sqrt((skip until b.size / 2).map {
        val v = (b[2*it].toInt() and 255) or (b[2*it+1].toInt() shl 8)
        v.toDouble().pow(2)
    }.average())
    @Test fun lengthsContinuityAndPassband() {
        for (rate in listOf(8000, 16000, 48000)) {
            for ((src, dst) in listOf(rate to 48000, 48000 to rate)) {
                val r = DirectPcmResampler(src, dst)
                val input = tone(src, 1000)
                val full = r.convert(input)
                assertEquals(dst * 2, full.size)
                r.reset()
                val split = input.asList().chunked(254).map { r.convert(it.toByteArray()) }.fold(ByteArray(0)) { a,b -> a+b }
                assertArrayEquals(full, split)
                assertTrue(rms(full, dst / 10) in 6800.0..7350.0)
                r.reset()
                repeat(50) { assertEquals(dst / 50 * 2, r.convert(ByteArray(src / 50 * 2)).size) }
                assertTrue(runCatching { r.convert(byteArrayOf(1)) }.isFailure)
            }
        }
    }
    @Test fun rejectsAliasingAndChecksRateOrder() {
        for (rate in listOf(8000, 16000)) {
            assertTrue(rms(DirectPcmResampler(48000, rate).convert(tone(48000, 12000)), rate / 10) < 30.0)
        }
        assertEquals(listOf(48000,16000,8000), ExperimentalDirectPolicy.candidateRates(30))
        assertEquals(listOf(16000), ExperimentalDirectPolicy.candidateRates(29))
        assertEquals(900000000L, PcmCaptureClock.frameEndNanos(7200,8000,1000000000L,1100000000L,8000))
    }
}
