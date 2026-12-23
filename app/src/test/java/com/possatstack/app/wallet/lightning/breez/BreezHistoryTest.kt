package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.Conversion
import breez_sdk_spark.ConversionAsset
import breez_sdk_spark.ConversionChain
import breez_sdk_spark.ConversionDetails
import breez_sdk_spark.ConversionInfo
import breez_sdk_spark.ConversionProvider
import breez_sdk_spark.ConversionSide
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentTokenMetadata
import breez_sdk_spark.PaymentType
import breez_sdk_spark.TokenTransactionType
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.history.BalanceChange
import com.possatstack.app.wallet.history.MovementAmount
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.MovementStatus
import com.possatstack.app.wallet.history.balanceChange
import com.possatstack.app.wallet.history.micros
import com.possatstack.app.wallet.history.sats
import com.possatstack.app.wallet.lightning.KeptIn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class BreezHistoryTest {
    private val access = FakeBreezAccess()
    private val history = BreezHistory(access)

    private fun amm(
        status: ConversionStatus = ConversionStatus.COMPLETED,
        fee: Long? = null,
        id: String = "c1",
    ) = ConversionInfo.Amm("pool", id, status, fee?.let(BigInteger::valueOf), null, null, null)

    private fun token(
        info: ConversionInfo? = null,
        identifier: String = BreezDollar.TOKEN,
        ticker: String = "USDB",
    ) = PaymentDetails.Token(
        metadata = PaymentTokenMetadata(identifier, "02", ticker, ticker, 6u, BigInteger.ZERO, true),
        txHash = "hash",
        txType = TokenTransactionType.TRANSFER,
        invoiceDetails = null,
        conversionInfo = info,
    )

    private fun spark(info: ConversionInfo? = null) = PaymentDetails.Spark(null, null, info)

    private fun side(
        amount: Long,
        isDollar: Boolean,
        fee: Long = 0,
    ) = ConversionSide(
        chain = ConversionChain.Spark,
        asset =
            if (isDollar) ConversionAsset("USDB", BreezDollar.TOKEN, 6u) else ConversionAsset("BTC", null, 0u),
        amount = BigInteger.valueOf(amount),
        fee = BigInteger.valueOf(fee),
    )

    private fun Payment.converted(
        from: ConversionSide,
        to: ConversionSide,
        status: ConversionStatus = ConversionStatus.COMPLETED,
    ) = copy(
        conversionDetails =
            ConversionDetails(status, listOf(Conversion(ConversionProvider.AMM, status, from, to, null))),
    )

    private suspend fun only(vararg payments: Payment) =
        history.apply { access.session.payments = payments.toList() }.movements(0).single()

    @Test
    fun `a converted sale is one movement with both sides`() =
        runTest {
            val sale =
                breezPayment(amount = 2_330L).converted(side(2_330L, false, fee = 5L), side(1_050_000L, true))
            val movement = only(sale)
            assertEquals(MovementKind.LIGHTNING_RECEIVED, movement.kind)
            assertEquals(KeptIn.DOLLAR, movement.keptIn)
            assertEquals(MovementConversion(sats(2_330L), micros(1_050_000L), listOf(sats(5L))), movement.conversion)
            assertEquals(BalanceChange(0L, DollarAmount(1_050_000L)), movement.balanceChange)
        }

    @Test
    fun `a sale whose conversion failed stays in bitcoin`() =
        runTest {
            val sale =
                breezPayment(amount = 2_330L)
                    .converted(side(2_330L, false), side(0L, true), ConversionStatus.FAILED)
            val movement = only(sale)
            assertNull(movement.conversion)
            assertEquals(KeptIn.BITCOIN, movement.keptIn)
            assertEquals(BalanceChange(2_330L), movement.balanceChange)
        }

    @Test
    fun `two loose halves become one conversion`() =
        runTest {
            val sent =
                breezPayment("s", PaymentType.SEND, 2_700L, details = spark(amm(fee = 7L)))
            val received = breezPayment("r", amount = 1_200_000L, details = token(amm()))
            val movement = only(sent, received)
            assertEquals(MovementKind.CONVERSION, movement.kind)
            assertEquals("r", movement.id)
            assertEquals(MovementConversion(sats(2_700L), micros(1_200_000L), listOf(sats(7L))), movement.conversion)
            assertEquals(BalanceChange(-2_700L, DollarAmount(1_200_000L)), movement.balanceChange)
        }

    @Test
    fun `half a conversion is not hidden`() =
        runTest {
            val sent =
                breezPayment(
                    type = PaymentType.SEND,
                    amount = 2_700L,
                    details = spark(amm(ConversionStatus.PENDING)),
                    status = PaymentStatus.PENDING,
                )
            val movement = only(sent)
            assertEquals(MovementKind.CONVERSION, movement.kind)
            assertEquals(MovementStatus.PENDING, movement.status)
            assertEquals(BalanceChange(-2_700L), movement.balanceChange)
        }

    @Test
    fun `money that came back from a conversion changes nothing`() =
        runTest {
            val returned =
                breezPayment(amount = 2_700L, details = spark(amm(ConversionStatus.REFUNDED)))
                    .converted(side(2_700L, false), side(2_700L, false), ConversionStatus.REFUNDED)
            val movement = only(returned)
            assertEquals(MovementKind.CONVERSION_RETURNED, movement.kind)
            assertEquals(BalanceChange(), movement.balanceChange)
        }

    @Test
    fun `a send paid from dollars takes dollars and leaves the change`() =
        runTest {
            val send =
                breezPayment(type = PaymentType.SEND, amount = 1_000L, fees = 4L)
                    .converted(side(480_000L, true), side(1_010L, false))
            val movement = only(send)
            assertEquals(MovementKind.LIGHTNING_SENT, movement.kind)
            assertEquals(BalanceChange(6L, DollarAmount(-480_000L)), movement.balanceChange)
        }

    @Test
    fun `a failed send that had already converted shows the conversion`() =
        runTest {
            val send =
                breezPayment(type = PaymentType.SEND, amount = 1_000L, fees = 4L, status = PaymentStatus.FAILED)
                    .converted(side(480_000L, true), side(1_010L, false))
            val movement = only(send)
            assertEquals(MovementKind.CONVERSION, movement.kind)
            assertEquals(MovementStatus.COMPLETED, movement.status)
            assertEquals(BalanceChange(1_010L, DollarAmount(-480_000L)), movement.balanceChange)
        }

    @Test
    fun `everything else shows up with its own kind`() =
        runTest {
            access.session.payments =
                listOf(
                    breezPayment("spark", details = spark()),
                    breezPayment("deposit", details = PaymentDetails.Deposit("tx", 0u)),
                    breezPayment("withdraw", PaymentType.SEND, details = PaymentDetails.Withdraw("tx", 0u, "bc1")),
                    breezPayment("token", amount = 2_500_000L, details = token(null, "btkn-other", "XYZ")),
                    breezPayment("empty", details = null),
                )
            val movements = history.movements(0).associateBy { it.id }
            assertEquals(MovementKind.SPARK_RECEIVED, movements.getValue("spark").kind)
            assertEquals(MovementKind.ONCHAIN_RECEIVED, movements.getValue("deposit").kind)
            assertEquals(MovementKind.ONCHAIN_SENT, movements.getValue("withdraw").kind)
            assertEquals(MovementAmount.Token("2.5 XYZ"), movements.getValue("token").amount)
            assertEquals(MovementKind.OTHER, movements.getValue("empty").kind)
        }

    @Test
    fun `reads every page and ignores repeated payments`() =
        runTest {
            access.session.payments = List(450) { breezPayment("p$it", timestampSeconds = it.toLong()) }
            access.session.isPageRepeating = true
            val movements = history.movements(5_999L)
            assertEquals(450, movements.size)
            assertEquals("p449", movements.first().id)
            assertEquals(5L, access.session.paymentsSince)
            assertTrue(access.session.pageCount >= 3)
        }
}
