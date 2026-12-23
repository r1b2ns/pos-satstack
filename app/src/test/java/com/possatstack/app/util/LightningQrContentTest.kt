package com.possatstack.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class LightningQrContentTest {
    @Test
    fun `uses the uppercase form that makes a smaller code`() {
        assertEquals("LIGHTNING:LNBC1P0I", lightningQrContent("lnbc1p0i"))
    }
}
