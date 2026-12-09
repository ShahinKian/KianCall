package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class ExperimentalDirectPolicyTest {
    @Test fun directRequiresExplicitOptInAndHelper() {
        for (sdk in 23..36) {
            assertFalse(ExperimentalDirectPolicy.offer(sdk, false, true))
            assertFalse(ExperimentalDirectPolicy.offer(sdk, true, false))
            assertEquals(sdk in 30..32, ExperimentalDirectPolicy.offer(sdk, true, true))
        }
    }

    @Test fun liveProbeMatchesTransportSampleRate() {
        assertEquals(48000, ExperimentalDirectPolicy.probeRate(30, 48000))
        assertEquals(48000, ExperimentalDirectPolicy.probeRate(32, 48000))
        assertEquals(16000, ExperimentalDirectPolicy.probeRate(26, 48000))
    }
}
