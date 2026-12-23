package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionDetails
import breez_sdk_spark.ConversionInfo
import breez_sdk_spark.ConversionPurpose
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentType
import breez_sdk_spark.SdkEvent
import com.possatstack.app.wallet.lightning.KeptIn
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningPayment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BreezEventMapperTest {
    @Test
    fun `pending receive becomes detected`() {
        assertEquals(
            LightningEvent.PaymentDetected("lnbcrt1"),
            BreezEventMapper.toLightningEvent(SdkEvent.PaymentPending(breezPayment())),
        )
    }

    @Test
    fun `succeeded receive becomes received with time in milliseconds`() {
        assertEquals(
            LightningEvent.PaymentReceived("payment-1", "lnbcrt1", 893L, 1_700_000_000_000L),
            BreezEventMapper.toLightningEvent(SdkEvent.PaymentSucceeded(breezPayment())),
        )
    }

    @Test
    fun `synced becomes synced`() {
        assertEquals(LightningEvent.Synced, BreezEventMapper.toLightningEvent(SdkEvent.Synced))
    }

    @Test
    fun `failed receives, on-chain and detail-less payments are ignored`() {
        val ignored =
            listOf(
                SdkEvent.PaymentPending(breezPayment(type = PaymentType.SEND)),
                SdkEvent.PaymentFailed(breezPayment()),
                SdkEvent.PaymentSucceeded(breezPayment(details = null)),
                SdkEvent.PaymentSucceeded(breezPayment(details = PaymentDetails.Withdraw("txid", 0u, "bcrt1q"))),
                SdkEvent.UnilateralExitStateChanged,
            )
        ignored.forEach { assertNull(it.toString(), BreezEventMapper.toLightningEvent(it)) }
    }

    @Test
    fun `finished sends never look like a sale`() {
        val payment = breezPayment(id = "send-1", type = PaymentType.SEND, fees = 5L)
        assertEquals(
            LightningEvent.PaymentSent("send-1", 5L, "lnbcrt1"),
            BreezEventMapper.toLightningEvent(SdkEvent.PaymentSucceeded(payment)),
        )
        assertEquals(
            LightningEvent.PaymentSendFailed("send-1", "lnbcrt1"),
            BreezEventMapper.toLightningEvent(SdkEvent.PaymentFailed(payment)),
        )
        val withoutDetails = breezPayment(id = "send-2", type = PaymentType.SEND, details = null)
        assertEquals(
            LightningEvent.PaymentSent("send-2", 0L),
            BreezEventMapper.toLightningEvent(SdkEvent.PaymentSucceeded(withoutDetails)),
        )
    }

    @Test
    fun `payment history keeps lightning receipts only`() {
        assertEquals(
            LightningPayment("payment-1", "lnbcrt1", 893L, "coffee", 1_700_000_000_000L),
            BreezEventMapper.toLightningPayment(breezPayment()),
        )
        val emptyMemo = breezPayment(details = lightningDetails(description = ""))
        val withoutMemo = BreezEventMapper.toLightningPayment(emptyMemo)
        assertEquals("payment-1", withoutMemo?.id)
        assertNull(withoutMemo?.memo)
        assertNull(BreezEventMapper.toLightningPayment(breezPayment(type = PaymentType.SEND)))
        assertNull(BreezEventMapper.toLightningPayment(breezPayment(details = null)))
    }

    @Test
    fun `conversion steps are neither sales nor sends`() {
        val info =
            ConversionInfo.Amm(
                "pool",
                "id",
                ConversionStatus.COMPLETED,
                null,
                ConversionPurpose.AutoConversion,
                null,
                null,
            )
        val details = PaymentDetails.Spark(null, null, info)
        val received = breezPayment(details = details)
        assertNull(BreezEventMapper.toLightningPayment(received))
        assertNull(BreezEventMapper.toLightningEvent(SdkEvent.PaymentSucceeded(received)))
        assertNull(BreezEventMapper.toSentPayment(breezPayment(type = PaymentType.SEND, details = details)))
        assertEquals("payment-1", BreezEventMapper.toSentPayment(breezPayment(type = PaymentType.SEND))?.id)
    }

    @Test
    fun `a receipt tells where the money stayed`() {
        mapOf(
            ConversionStatus.COMPLETED to KeptIn.DOLLAR,
            ConversionStatus.PENDING to KeptIn.CONVERTING,
            ConversionStatus.REFUNDED to KeptIn.BITCOIN,
        ).forEach { (status, keptIn) ->
            val payment = breezPayment().copy(conversionDetails = ConversionDetails(status, emptyList()))
            assertEquals(keptIn, BreezEventMapper.toLightningPayment(payment)?.keptIn)
        }
        assertNull(BreezEventMapper.toLightningPayment(breezPayment())?.keptIn)
    }
}
