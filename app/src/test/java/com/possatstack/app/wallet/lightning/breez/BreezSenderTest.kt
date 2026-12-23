package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.Bip21Details
import breez_sdk_spark.BitcoinAddressDetails
import breez_sdk_spark.BitcoinNetwork
import breez_sdk_spark.ConversionEstimate
import breez_sdk_spark.ConversionOptions
import breez_sdk_spark.ConversionType
import breez_sdk_spark.FeePolicy
import breez_sdk_spark.InputType
import breez_sdk_spark.LightningAddressDetails
import breez_sdk_spark.Network
import breez_sdk_spark.PaymentRequestSource
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.PrepareLnurlPayResponse
import breez_sdk_spark.SdkException
import breez_sdk_spark.SendPaymentOptions
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.UnsupportedKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger

class BreezSenderTest {
    private val session = FakeBreezSession()
    private val sender = BreezSender(session, Network.REGTEST)
    private val invoice = SendTarget.Invoice("lnbcrt50", 50L, "lunch", 1_600_000L)
    private val openInvoice = invoice.copy(amountSats = null)
    private val address = SendTarget.Address("ana@example.com", "ana@example.com", "example.com", 2L, 1_000L)

    private suspend fun expect(
        error: WalletError,
        block: suspend () -> Unit,
    ) {
        try {
            block()
            fail("expected $error")
        } catch (actual: WalletError) {
            assertEquals(error, actual)
        }
    }

    private fun bitcoinAddress() =
        InputType.BitcoinAddress(
            BitcoinAddressDetails("bcrt1q", BitcoinNetwork.REGTEST, PaymentRequestSource(null, null)),
        )

    private fun lnurlResponse(
        amountSats: ULong,
        invoiceMsat: ULong,
        policy: FeePolicy = FeePolicy.FEES_EXCLUDED,
    ) = PrepareLnurlPayResponse(
        amountSats = amountSats,
        comment = null,
        payRequest = payRequest(),
        feeSats = 4UL,
        invoiceDetails = invoiceDetails(bolt11 = "lnbcrt-lnurl", amountMsat = invoiceMsat),
        successAction = null,
        conversionEstimate = null,
        feePolicy = policy,
    )

    @Test
    fun `reads an invoice and rounds a fraction of a sat up`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails(amountMsat = 49_001UL))
            assertEquals(invoice, sender.read(" lnbcrt50 "))
            session.parsed = InputType.Bolt11Invoice(invoiceDetails(amountMsat = null, description = ""))
            assertEquals(invoice.copy(amountSats = null, description = null), sender.read("lnbcrt50"))
        }

    @Test
    fun `an invoice from another network is refused when read`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails(network = BitcoinNetwork.BITCOIN))
            expect(WalletError.WrongNetwork) { sender.read("lnbc50") }
        }

    @Test
    fun `a mixed code uses the lightning invoice inside it`() =
        runTest {
            val methods = listOf(bitcoinAddress(), InputType.Bolt11Invoice(invoiceDetails()))
            session.parsed = InputType.Bip21(Bip21Details(null, null, "bitcoin:x", emptyList(), null, null, methods))
            assertEquals(invoice, sender.read("bitcoin:x?lightning=lnbcrt50"))
            session.parsed =
                InputType.Bip21(Bip21Details(null, null, "bitcoin:x", emptyList(), null, null, methods.take(1)))
            expect(WalletError.UnsupportedRequest(UnsupportedKind.ON_CHAIN)) { sender.read("bitcoin:x") }
        }

    @Test
    fun `reads an address with limits in whole sats`() =
        runTest {
            session.parsed = InputType.LightningAddress(LightningAddressDetails("ana@example.com", payRequest()))
            assertEquals(address, sender.read("ana@example.com"))
        }

    @Test
    fun `tells an unknown text from an address that does not answer`() =
        runTest {
            session.parseFailure = SdkException.InvalidInput("nope")
            expect(WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)) { sender.read("hello") }
            expect(WalletError.RecipientUnavailable) { sender.read("ana@example.com") }
        }

    @Test
    fun `quotes a fixed invoice with the fee on top`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails())
            val quote = sender.quote(invoice, 50L, feeIncluded = false)
            assertEquals(listOf(50L, 4L, 54L), listOf(quote.amountSats, quote.feeSats, quote.totalSats))
            assertNull(session.prepareRequests.single().amount)
            assertEquals(FeePolicy.FEES_EXCLUDED, session.prepareRequests.single().feePolicy)
        }

    @Test
    fun `sending everything takes the fee from the balance`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails(amountMsat = null))
            val quote = sender.quote(openInvoice, 300L, feeIncluded = true)
            assertEquals(296L, quote.amountSats)
            assertEquals(300L, quote.totalSats)
            assertEquals(BigInteger.valueOf(300L), session.prepareRequests.single().amount)
        }

    @Test
    fun `an address quote checks the invoice the server returned`() =
        runTest {
            session.parsed = InputType.LightningAddress(LightningAddressDetails("ana@example.com", payRequest()))
            session.lnurlResponse = lnurlResponse(100UL, 100_000UL)
            val quote = sender.quote(address, 100L, feeIncluded = false)
            assertEquals("lnbcrt-lnurl", quote.invoice)
            assertEquals(104L, quote.totalSats)

            session.lnurlResponse = lnurlResponse(300UL, 296_000UL, FeePolicy.FEES_INCLUDED)
            assertEquals(300L, sender.quote(address, 300L, feeIncluded = true).totalSats)

            session.lnurlResponse = lnurlResponse(100UL, 900_000UL)
            expect(WalletError.RecipientUnavailable) { sender.quote(address, 100L, feeIncluded = false) }
        }

    @Test
    fun `an address that changes server between reading and quoting is refused`() =
        runTest {
            val other = payRequest(domain = "evil.example")
            session.parsed = InputType.LightningAddress(LightningAddressDetails("ana@example.com", other))
            expect(WalletError.RecipientUnavailable) { sender.quote(address, 100L, feeIncluded = false) }
            assertTrue(session.lnurlRequests.isEmpty())
        }

    @Test
    fun `sends over lightning with the given id`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails())
            session.sendResult = Result.success(breezPayment(type = PaymentType.SEND, fees = 4L))
            val quote = sender.quote(invoice, 50L, feeIncluded = false)
            assertEquals(SendState(SendStatus.SENT, 4L), sender.send(quote, "key"))
            val request = session.sendRequests.single()
            assertEquals("key", request.idempotencyKey)
            assertEquals(SendPaymentOptions.Bolt11Invoice(false, 30u), request.options)

            session.parsed = InputType.LightningAddress(LightningAddressDetails("ana@example.com", payRequest()))
            session.lnurlResponse = lnurlResponse(100UL, 100_000UL)
            sender.send(sender.quote(address, 100L, feeIncluded = false), "key-2")
            assertEquals("key-2", session.lnurlSends.single().idempotencyKey)
        }

    @Test
    fun `only errors raised before the money moves count as rejected`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails())
            val quote = sender.quote(invoice, 50L, feeIncluded = false)
            mapOf(
                SdkException.InsufficientFunds(null) to WalletError.InsufficientFunds,
                SdkException.InvalidInput("Invoice has expired") to WalletError.InvoiceExpired,
                SdkException.SparkException("Fee exceeds maximum allowed fee 5 > 4") to WalletError.FeeChanged,
                SdkException.Generic("Fee increased since prepare. Please retry.") to WalletError.FeeChanged,
                SdkException.SparkException("Invoice network does not match") to WalletError.WrongNetwork,
            ).forEach { (failure, reason) ->
                session.sendResult = Result.failure(failure)
                expect(WalletError.SendRejected(reason)) { sender.send(quote, "key") }
            }
            listOf(SdkException.NetworkException("offline"), SdkException.Generic("boom")).forEach { failure ->
                session.sendResult = Result.failure(failure)
                try {
                    sender.send(quote, "key")
                    fail("expected $failure")
                } catch (actual: SdkException) {
                    assertEquals(failure, actual)
                }
            }
        }

    @Test
    fun `an amount outside what the recipient accepts is explained`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails(amountMsat = null))
            session.prepareFailure = SdkException.InvalidInput("Amount too small to cover fees")
            expect(WalletError.AmountOutOfRange) { sender.quote(openInvoice, 1L, feeIncluded = true) }
        }

    @Test
    fun `a finished local payment answers without asking the operators`() =
        runTest {
            session.stored = breezPayment(type = PaymentType.SEND, fees = 4L)
            assertEquals(SendState(SendStatus.SENT, 4L), sender.find("key", "lnbcrt50"))
            assertTrue(session.statusRequests.isEmpty())
        }

    @Test
    fun `a stale pending payment takes the answer of the operators`() =
        runTest {
            session.stored = breezPayment(type = PaymentType.SEND, status = PaymentStatus.PENDING, fees = 4L)
            session.status = PaymentStatus.FAILED
            assertEquals(SendStatus.FAILED, sender.find("key", "lnbcrt50")?.status)
            session.status = null
            assertEquals(SendStatus.PENDING, sender.find("key", "lnbcrt50")?.status)
        }

    @Test
    fun `an unknown send is not found, and a storage problem is not mistaken for that`() =
        runTest {
            assertNull(sender.find("key", "lnbcrt50"))
            session.storedFailure =
                SdkException.StorageException("Underlying implementation error: Query returned no rows")
            assertNull(sender.find("key", "lnbcrt50"))
            session.status = PaymentStatus.COMPLETED
            assertEquals(SendState(SendStatus.SENT, null), sender.find("key", "lnbcrt50"))
            session.storedFailure = SdkException.StorageException("disk")
            try {
                sender.find("key", "lnbcrt50")
                fail("expected a storage failure")
            } catch (actual: SdkException.StorageException) {
                assertEquals(session.storedFailure, actual)
            }
        }

    private fun conversion(dollars: Long) =
        ConversionEstimate(
            options = ConversionOptions(ConversionType.ToBitcoin("token"), null, null),
            amountIn = BigInteger.valueOf(dollars),
            amountOut = BigInteger.valueOf(54L),
            fee = BigInteger.ONE,
            amountAdjustment = null,
        )

    @Test
    fun `a send paid from dollars never carries the id the SDK refuses`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails())
            session.conversion = conversion(25_000L)
            val quote = sender.quote(invoice, 50L, feeIncluded = false)
            assertEquals(DollarAmount(25_000L), quote.dollars)
            sender.send(quote, "key")
            assertNull(session.sendRequests.single().idempotencyKey)

            session.parsed = InputType.LightningAddress(LightningAddressDetails("ana@example.com", payRequest()))
            session.lnurlResponse = lnurlResponse(100UL, 100_000UL).copy(conversionEstimate = conversion(50_000L))
            sender.send(sender.quote(address, 100L, feeIncluded = false), "key-2")
            assertNull(session.lnurlSends.single().idempotencyKey)
        }

    @Test
    fun `sending everything can start from the whole dollar balance`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails(amountMsat = null))
            session.conversion = conversion(2_000_000L)
            sender.quote(openInvoice, 2_000L, feeIncluded = true, dollars = DollarAmount(2_000_000L))
            val request = session.prepareRequests.single()
            assertEquals(BigInteger.valueOf(2_000_000L), request.amount)
            assertEquals(BreezDollar.TOKEN, request.tokenIdentifier)
            assertEquals(BreezDollar.toBitcoin, request.conversionOptions?.conversionType)
            assertEquals(FeePolicy.FEES_INCLUDED, request.feePolicy)
        }

    @Test
    fun `a send paid from dollars is found by its invoice`() =
        runTest {
            session.status = PaymentStatus.COMPLETED
            assertEquals(SendStatus.SENT, sender.find("record-id", "lnbcrt50")?.status)
            assertEquals(listOf("lnbcrt50"), session.statusRequests)
        }
}
