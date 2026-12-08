package app.ezcall.android.legacy

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacySmsWindowTest {
    @Test fun countLimitRetainsNewest() {
        val window = LegacySmsWindow<String>(2, 100) { it.length }
        listOf("a", "b", "c").forEach(window::add)
        assertEquals(listOf("b", "c"), window.snapshot())
    }

    @Test fun byteBudgetEvictsOldestAndRejectsOversize() {
        val window = LegacySmsWindow<String>(20, 8) { it.length }
        listOf("1234", "5678", "abc", "0123456789").forEach(window::add)
        assertEquals(listOf("5678", "abc"), window.snapshot())
        window.clear()
        window.add("12345678")
        assertEquals(listOf("12345678"), window.snapshot())
    }
}
