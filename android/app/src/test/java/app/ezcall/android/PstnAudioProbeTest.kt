package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class PstnAudioProbeTest {
    @Test fun missingApisNeverAdvertiseTwoWay() {
        for (sdk in 23..36) {
            assertFalse(PstnAudioProbe(sdk, true, false, true, true).eligible)
            assertFalse(PstnAudioProbe(sdk, true, true, false, true).eligible)
        }
    }
    @Test fun oldBackportIsNotValidatedByReflectionAlone() {
        assertEquals("older_platform_unvalidated", PstnAudioProbe(32, true, true, true, true).reason)
    }
    @Test fun hardwareMustReportSupport() {
        assertFalse(PstnAudioProbe(33, true, true, true, false).eligible)
        assertTrue(PstnAudioProbe(33, true, true, true, true).eligible)
    }
    @Test fun networkOnlyHelperIsNotAudioReady() {
        assertEquals(CallAudio.Status.NONE, audioCapabilityStatus(AudioBridge.CAN_CONTROL_NETWORK))
        assertEquals(CallAudio.Status.LISTEN, audioCapabilityStatus(AudioBridge.CAN_CAPTURE))
        assertEquals(CallAudio.Status.TWO_WAY, audioCapabilityStatus(AudioBridge.CAN_INJECT))
    }
}
