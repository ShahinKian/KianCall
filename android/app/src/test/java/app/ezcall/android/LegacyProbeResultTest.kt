package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyProbeResultTest {
    @Test fun roundTrip() {
        LegacyProbeResult.entries.forEach {
            assertEquals(it, LegacyProbeResult.fromWire(byteArrayOf(it.wire.toByte())))
        }
    }

    @Test fun malformedCannotReportSuccess() {
        assertEquals(LegacyProbeResult.UNAVAILABLE, LegacyProbeResult.fromWire(byteArrayOf()))
        assertEquals(LegacyProbeResult.UNAVAILABLE, LegacyProbeResult.fromWire(byteArrayOf(1, 1)))
        assertEquals(LegacyProbeResult.UNAVAILABLE, LegacyProbeResult.fromWire(byteArrayOf(99)))
    }
}
