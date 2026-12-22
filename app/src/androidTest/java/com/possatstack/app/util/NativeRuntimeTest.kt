package com.possatstack.app.util

import org.junit.Assert.assertTrue
import org.junit.Test

class NativeRuntimeTest {
    @Test
    fun jnaIsReadyBeforeTheWalletsStart() {
        assertTrue(NativeRuntime.initializeJna())
    }
}
