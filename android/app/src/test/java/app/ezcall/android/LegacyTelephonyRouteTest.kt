package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class LegacyTelephonyRouteTest {
    @Test fun onlyConfirmedModemEndpointsQualify() {
        val modem = 18
        assertTrue(LegacyTelephonyRoute.safe(modem, modem, modem))
        assertFalse(LegacyTelephonyRoute.safe(null, modem, modem))
        assertFalse(LegacyTelephonyRoute.safe(modem, null, modem))
        assertFalse(LegacyTelephonyRoute.safe(15, modem, modem))
        assertFalse(LegacyTelephonyRoute.safe(modem, 2, modem))
        assertFalse(LegacyTelephonyRoute.safe(null, null, modem))
    }
}
