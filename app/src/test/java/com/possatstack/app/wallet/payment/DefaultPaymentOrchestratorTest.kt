package com.possatstack.app.wallet.payment

import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultPaymentOrchestratorTest {
    private val orchestrator =
        DefaultPaymentOrchestrator(
            lightningEngine = FakeLightningEngine(),
            rateProvider = FakeExchangeRateProvider(),
            chargeRecords = FakeChargeRecordStore(),
            scope = TestScope(UnconfinedTestDispatcher()),
        )

    @After
    fun tearDown() = orchestrator.shutdown()

    @Test
    fun `chargeStatus for unknown id returns an empty flow`() =
        runTest {
            assertEquals(emptyList<ChargeStatus>(), orchestrator.chargeStatus("unknown").toList())
        }

    @Test
    fun `cancelCharge on unknown id is a no-op`() =
        runTest {
            orchestrator.cancelCharge("unknown")
            assertNull(orchestrator.getCharge("unknown"))
        }
}
