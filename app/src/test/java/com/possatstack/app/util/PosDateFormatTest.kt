package com.possatstack.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PosDateFormatTest {
    @Test
    fun `countdown shows minutes and seconds rounded up`() {
        assertEquals("10:00", PosDateFormat.countdown(600_000L))
        assertEquals("10:00", PosDateFormat.countdown(599_001L))
        assertEquals("9:59", PosDateFormat.countdown(599_000L))
        assertEquals("0:01", PosDateFormat.countdown(1L))
        assertEquals("0:00", PosDateFormat.countdown(0L))
    }
}
