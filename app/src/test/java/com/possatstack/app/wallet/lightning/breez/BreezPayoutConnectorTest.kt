package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionInfo
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.CrossChainAcceptedAsset
import breez_sdk_spark.CrossChainAddressDetails
import breez_sdk_spark.CrossChainAddressFamily
import breez_sdk_spark.CrossChainFeeMode
import breez_sdk_spark.CrossChainProvider
import breez_sdk_spark.CrossChainProviderContext
import breez_sdk_spark.CrossChainRouteLimits
import breez_sdk_spark.CrossChainRoutePair
import breez_sdk_spark.FeePolicy
import breez_sdk_spark.InputType
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentTokenMetadata
import breez_sdk_spark.PaymentType
import breez_sdk_spark.PrepareSendPaymentResponse
import breez_sdk_spark.SdkException
import breez_sdk_spark.SendPaymentMethod
import breez_sdk_spark.SparkAsset
import breez_sdk_spark.TokenTransactionType
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.UnsupportedKind
import com.possatstack.app.wallet.payout.PayoutAsset
import com.possatstack.app.wallet.payout.PayoutNetwork
import com.possatstack.app.wallet.payout.PayoutSource
import com.possatstack.app.wallet.payout.PayoutState
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.payoutRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger
import java.time.Instant

class BreezPayoutConnectorTest {
    private val access = FakeBreezAccess()
    private val session = access.session
    private val connector = BreezPayoutConnector(access)
    private val dollarToken = SparkAsset.Token(BreezDollar.TOKEN)

    init {
        session.parsed =
            InputType.CrossChainAddress(
                CrossChainAddressDetails(ADDRESS, CrossChainAddressFamily.EVM, null, null, null),
            )
        session.routes = listOf(pair())
    }

    private fun pair(
        chain: String = "polygon",
        asset: String = "USDT",
        decimals: Int = 6,
        accepted: List<SparkAsset> = listOf(SparkAsset.Bitcoin, dollarToken),
        minimumCents: ULong = 80UL,
        provider: CrossChainProvider = CrossChainProvider.ORCHESTRA,
    ) = CrossChainRoutePair(
        provider = provider,
        chain = chain,
        chainId = null,
        asset = asset,
        contractAddress = null,
        decimals = decimals.toUByte(),
        exactOutEligible = false,
        acceptedAssets =
            accepted.map { CrossChainAcceptedAsset(it, CrossChainRouteLimits(null, null, minimumCents, null)) },
        deliveryMethods = emptyList(),
        requestedAmount = null,
    )

    private fun response(
        pair: CrossChainRoutePair = pair(),
        deposit: Long = 5_000_000L,
        token: String? = BreezDollar.TOKEN,
        scale: BigInteger = BigInteger.ONE,
    ) = PrepareSendPaymentResponse(
        paymentMethod =
            SendPaymentMethod.CrossChainAddress(
                route = pair,
                recipientAddress = ADDRESS,
                amountIn = BigInteger.valueOf(deposit),
                assetAmountIn = BigInteger.valueOf(5_000_000L) * scale,
                estimatedOut = BigInteger.valueOf(4_980_000L) * scale,
                feeAmount = BigInteger.valueOf(20_000L) * scale,
                serviceFeeAmount = BigInteger.ZERO,
                serviceFeeAsset = null,
                serviceFeeAssetDecimals = null,
                sourceTransferFeeSats = 0UL,
                feeMode = CrossChainFeeMode.FEES_INCLUDED,
                expiresAt = "2026-12-22T20:21:40.240Z",
                providerContext =
                    CrossChainProviderContext.Orchestra("quote-a", "spark1deposit", BigInteger.valueOf(deposit)),
            ),
        amount = BigInteger.valueOf(deposit),
        tokenIdentifier = token,
        conversionEstimate = null,
        feePolicy = FeePolicy.FEES_INCLUDED,
    )

    private fun orchestra(
        status: ConversionStatus,
        quoteId: String = "quote-a",
        delivered: Long? = null,
    ) = ConversionInfo.Orchestra(
        orderId = "order",
        quoteId = quoteId,
        readToken = null,
        chain = "polygon",
        chainId = null,
        asset = "USDT",
        recipientAddress = ADDRESS,
        assetAmountIn = null,
        estimatedOut = BigInteger.valueOf(4_980_000L),
        deliveredAmount = delivered?.let(BigInteger::valueOf),
        externalTxHash = delivered?.let { "0xhash" },
        refundTxHash = null,
        status = status,
        feeAmount = null,
        serviceFeeAmount = null,
        serviceFeeAsset = null,
        serviceFeeAssetDecimals = null,
        assetDecimals = 6u,
        assetContract = null,
    )

    private fun tokenPayment(
        info: ConversionInfo?,
        amount: Long = 5_000_000L,
        status: PaymentStatus = PaymentStatus.COMPLETED,
    ) = breezPayment(
        type = PaymentType.SEND,
        amount = amount,
        status = status,
        details =
            PaymentDetails.Token(
                metadata =
                    PaymentTokenMetadata(BreezDollar.TOKEN, "02", "Bitcoin USD", "USDB", 6u, BigInteger.ZERO, true),
                txHash = "hash",
                txType = TokenTransactionType.TRANSFER,
                invoiceDetails = null,
                conversionInfo = info,
            ),
    )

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

    @Test
    fun `lists only known networks and assets, cheapest suggestion first`() =
        runTest {
            session.routes =
                listOf(
                    pair("tron", minimumCents = 500UL),
                    pair("polygon", "USDC"),
                    pair("polygon"),
                    pair("sei"),
                    pair("base", "EURC"),
                    pair("base", accepted = listOf(SparkAsset.Token("other"))),
                    pair("base", provider = CrossChainProvider.BOLTZ),
                )
            val routes = connector.routes(ADDRESS)
            assertEquals(
                listOf(
                    PayoutNetwork.POLYGON to PayoutAsset.USDT,
                    PayoutNetwork.TRON to PayoutAsset.USDT,
                    PayoutNetwork.POLYGON to PayoutAsset.USDC,
                ),
                routes.map { it.network to it.asset },
            )
            assertEquals(DollarAmount.ofCents(500L), routes[1].minimum)
            assertEquals(PayoutSource.entries.toSet(), routes[0].sources)
        }

    @Test
    fun `refuses what is not an address on another network`() =
        runTest {
            session.parsed = InputType.Bolt11Invoice(invoiceDetails())
            expect(WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)) { connector.routes("lnbc1") }
            session.parseFailure = SdkException.InvalidInput("nope")
            expect(WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)) { connector.routes("hello") }
            session.parseFailure = SdkException.NetworkException("offline")
            expect(WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)) {
                connector.routes(ADDRESS)
            }
        }

    @Test
    fun `quotes dollars with the fee inside the amount`() =
        runTest {
            session.payoutResponse = response()
            val quote = connector.quote(ADDRESS, connector.routes(ADDRESS).single(), PayoutSource.DOLLARS, 5_000_000L)
            assertEquals(DollarAmount(4_980_000L), quote.receives)
            assertEquals(DollarAmount(20_000L), quote.cost)
            assertEquals(0.4, quote.costPercent, 0.001)
            assertEquals("quote-a", quote.reference)
            assertEquals(Instant.parse("2026-12-22T20:21:40.240Z").toEpochMilli(), quote.expiresAtEpochMs)
            val request = session.prepareRequests.single()
            assertEquals(BreezDollar.TOKEN, request.tokenIdentifier)
            assertEquals(FeePolicy.FEES_INCLUDED, request.feePolicy)
        }

    @Test
    fun `reads assets with eighteen decimals`() =
        runTest {
            val bsc = pair("bsc", decimals = 18)
            session.routes = listOf(bsc)
            session.payoutResponse = response(bsc, scale = BigInteger.TEN.pow(12))
            val quote = connector.quote(ADDRESS, connector.routes(ADDRESS).single(), PayoutSource.DOLLARS, 5_000_000L)
            assertEquals(DollarAmount(4_980_000L), quote.receives)
        }

    @Test
    fun `refuses a quote that takes something else than what was asked`() =
        runTest {
            val route = connector.routes(ADDRESS).single()
            session.payoutResponse = response(token = BreezDollar.TOKEN)
            expect(WalletError.RouteUnavailable) { connector.quote(ADDRESS, route, PayoutSource.BITCOIN, 11_000L) }
            session.payoutResponse = response(deposit = 5_000_001L)
            expect(WalletError.RouteUnavailable) { connector.quote(ADDRESS, route, PayoutSource.DOLLARS, 5_000_000L) }
        }

    @Test
    fun `explains why a quote was refused`() =
        runTest {
            val route = connector.routes(ADDRESS).single()
            mapOf(
                SdkException.CrossChainAmountOutOfRange("small", true, null, 500UL, "") to WalletError.AmountOutOfRange,
                SdkException.CrossChainRouteUnavailable("off", true, "") to WalletError.RouteUnavailable,
                SdkException.InsufficientFunds(null) to WalletError.InsufficientFunds,
                SdkException.NetworkException("recipientAddress is a token contract or burn address on x") to
                    WalletError.UnsafeAddress,
            ).forEach { (failure, error) ->
                session.prepareFailure = failure
                expect(error) { connector.quote(ADDRESS, route, PayoutSource.DOLLARS, 5_000_000L) }
            }
        }

    @Test
    fun `only a bitcoin withdrawal carries the id`() =
        runTest {
            val route = connector.routes(ADDRESS).single()
            session.sendResult = Result.success(tokenPayment(orchestra(ConversionStatus.PENDING)))
            session.payoutResponse = response()
            val dollars = connector.quote(ADDRESS, route, PayoutSource.DOLLARS, 5_000_000L)
            assertEquals(PayoutState(PayoutStatus.DELIVERING), connector.pay(dollars, "id-1"))
            session.payoutResponse = response(deposit = 11_000L, token = null)
            connector.pay(connector.quote(ADDRESS, route, PayoutSource.BITCOIN, 11_000L), "id-2")
            assertEquals(listOf(null, "id-2"), session.sendRequests.map { it.idempotencyKey })
        }

    @Test
    fun `an error only counts as refused when no money moved`() =
        runTest {
            session.payoutResponse = response()
            val quote = connector.quote(ADDRESS, connector.routes(ADDRESS).single(), PayoutSource.DOLLARS, 5_000_000L)
            session.sendResult =
                Result.failure(SdkException.InvalidInput("Cross-chain quote has expired. Please re-prepare."))
            expect(WalletError.SendRejected(WalletError.QuoteExpired)) { connector.pay(quote, "id") }
            session.sendResult = Result.failure(SdkException.NetworkException("offline"))
            expect(
                WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK),
            ) { connector.pay(quote, "id") }

            access.state.value = LightningEngineState.Stopped
            val sent = session.sendRequests.size
            expect(
                WalletError.SendRejected(WalletError.LightningUnavailable(LightningUnavailableReason.NOT_STARTED)),
            ) { connector.pay(quote, "id") }
            assertEquals(sent, session.sendRequests.size)
        }

    @Test
    fun `finds a dollar withdrawal by its quote`() =
        runTest {
            val record = payoutRecord("a", createdAt = 1_000_000L)
            session.tokenPayments =
                listOf(
                    tokenPayment(orchestra(ConversionStatus.COMPLETED, "other", 1L)),
                    tokenPayment(orchestra(ConversionStatus.COMPLETED, "quote-a", 4_970_000L)),
                )
            assertEquals(
                PayoutState(PayoutStatus.DELIVERED, DollarAmount(4_970_000L), "0xhash"),
                connector.find(record),
            )
            assertEquals(940L, session.tokenSendsSince)
        }

    @Test
    fun `a transfer without details is unconfirmed, never missing`() =
        runTest {
            val record = payoutRecord("a", createdAt = 1_000_000L)
            assertNull(connector.find(record))
            session.tokenPayments = listOf(tokenPayment(null, amount = 1L))
            assertNull(connector.find(record))
            session.tokenPayments = listOf(tokenPayment(null))
            assertEquals(PayoutStatus.UNCONFIRMED, connector.find(record)?.status)
        }

    @Test
    fun `finds a bitcoin withdrawal by its id and maps every result`() =
        runTest {
            val record = payoutRecord("a", source = PayoutSource.BITCOIN)
            assertNull(connector.find(record))
            mapOf(
                ConversionStatus.PENDING to PayoutStatus.DELIVERING,
                ConversionStatus.REFUND_NEEDED to PayoutStatus.REFUNDING,
                ConversionStatus.REFUNDED to PayoutStatus.REFUNDED,
                ConversionStatus.FAILED to PayoutStatus.UNCONFIRMED,
            ).forEach { (conversion, status) ->
                session.stored =
                    breezPayment(
                        type = PaymentType.SEND,
                        details = PaymentDetails.Spark(null, null, orchestra(conversion)),
                    )
                assertEquals(status, connector.find(record)?.status)
            }
            session.stored = tokenPayment(orchestra(ConversionStatus.PENDING), status = PaymentStatus.FAILED)
            assertEquals(PayoutStatus.FAILED, connector.find(record)?.status)
            session.stored = null
            session.storedFailure = SdkException.StorageException("disk")
            try {
                connector.find(record)
                fail("expected a storage failure")
            } catch (exception: WalletError) {
                assertTrue(exception is WalletError.LightningUnavailable)
            }
        }

    private companion object {
        const val ADDRESS = "0x1111111111111111111111111111111111111111"
    }
}
