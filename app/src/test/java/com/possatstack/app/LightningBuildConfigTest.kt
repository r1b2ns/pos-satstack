package com.possatstack.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightningBuildConfigTest {
    @Test
    fun `lightning network is mainnet or regtest`() {
        assertTrue(BuildConfig.LIGHTNING_NETWORK in setOf("mainnet", "regtest"))
    }

    @Test
    fun `breez api key has no surrounding whitespace`() {
        assertEquals(BuildConfig.BREEZ_API_KEY.trim(), BuildConfig.BREEZ_API_KEY)
    }

    @Test
    fun `breez sdk network enum is on the classpath`() {
        val names = breez_sdk_spark.Network.values().map { it.name }
        assertTrue("MAINNET" in names)
        assertTrue("REGTEST" in names)
    }
}
