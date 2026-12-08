package app.ezcall.android.legacy

import org.junit.Assert.*
import org.junit.Test

class LegacyCommandLedgerTest {
    @Test fun noReplayOrEviction() {
        val ledger = LegacyCommandLedger(2)
        assertTrue(ledger.reserve("sms", "a"))
        ledger.finish("a", true, "sent")
        assertFalse(ledger.reserve("sms", "a"))
        assertTrue(ledger.result("a")!!.sent)
        assertTrue(ledger.reserve("call", "b"))
        assertFalse(ledger.reserve("sms", "c"))
        assertFalse(ledger.reserve("sms", "a"))
    }
    @Test fun validatesNumbersAndUnicodeSms() {
        assertEquals("+989121234567", LegacyCommandLedger.number("+۹۸ ۹۱۲ ۱۲۳۴۵۶۷"))
        for (invalid in listOf("*123#", "112", "911", "1234567;123", "tel:1234567", "")) {
            assertNull(LegacyCommandLedger.number(invalid))
        }
        assertTrue(LegacyCommandLedger.validBody("سلام"))
        assertFalse(LegacyCommandLedger.validBody(" "))
        assertFalse(LegacyCommandLedger.validBody("ش".repeat(513)))
    }
}
