package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class DirectSessionGrantTest {
    @Test fun requiresFreshProbeAndConsumesOnce() {
        var now = 100L
        val grant = DirectSessionGrant({ now }, 1000)
        assertFalse(grant.claim())
        grant.record(true)
        assertTrue(grant.claim())
        assertFalse(grant.claim())
        grant.record(true)
        now += 1000
        assertFalse(grant.claim())
        grant.record(true)
        grant.record(false)
        assertFalse(grant.claim())
    }
    @Test fun failsClosedOnUnverifiedCallOrReadiness() {
        assertTrue(ExperimentalDirectPolicy.allowsCall(true, true, false, false))
        assertFalse(ExperimentalDirectPolicy.allowsCall(true, true, true, false))
        assertFalse(ExperimentalDirectPolicy.allowsCall(true, true, null, false))
        assertFalse(ExperimentalDirectPolicy.allowsCall(true, false, false, false))
        assertFalse(ExperimentalDirectPolicy.allowsCall(false, true, false, false))
        assertFalse(ExperimentalDirectPolicy.allowsCall(true, true, false, true))
        assertTrue(ExperimentalDirectPolicy.freshFrame(1,1))
        assertFalse(ExperimentalDirectPolicy.freshFrame(0,1))
        assertFalse(ExperimentalDirectPolicy.freshFrame(1,2))
    }
}
