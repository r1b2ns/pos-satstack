package com.possatstack.app.wallet.payment

import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import java.math.BigDecimal
import java.util.UUID

class FakePaymentOrchestrator : PaymentOrchestrator {
    var availableMethodsResult: List<PaymentMethod> = listOf(PaymentMethod.Lightning)
    var createChargeResult: Result<Charge>? = null
    var createdAtEpochMs = 0L

    private val charges = mutableMapOf<String, Charge>()
    private val statuses = mutableMapOf<String, MutableStateFlow<ChargeStatus>>()

    val createCount: Int
        get() = createRequests.size
    val createRequests = mutableListOf<Triple<PaymentMethod, FiatAmount, String?>>()
    val cancelledIds = mutableListOf<String>()
    val refreshedIds = mutableListOf<String>()

    override suspend fun availableMethods(): List<PaymentMethod> = availableMethodsResult

    override suspend fun createCharge(
        method: PaymentMethod,
        amount: FiatAmount,
        memo: String?,
    ): Charge {
        createRequests += Triple(method, amount, memo)
        createChargeResult?.let { return it.getOrThrow() }
        val id = UUID.randomUUID().toString()
        val charge =
            Charge(
                id = id,
                method = method,
                amountSats = amount.minorUnits,
                memo = memo,
                payload = ChargePayload.LightningInvoice("lnbcfake$createCount"),
                createdAtEpochMs = createdAtEpochMs,
                fiatAmount = amount,
                rate = ExchangeRate(CurrencyCode.BRL, BigDecimal(1_000_000), "fake", createdAtEpochMs),
                expiresAtEpochMs = createdAtEpochMs + EXPIRY_MS,
            )
        charges[id] = charge
        statuses[id] = MutableStateFlow(ChargeStatus.Pending)
        return charge
    }

    override fun chargeStatus(chargeId: String): Flow<ChargeStatus> = statuses[chargeId]?.asStateFlow() ?: emptyFlow()

    override suspend fun cancelCharge(chargeId: String) {
        cancelledIds += chargeId
        statuses[chargeId]?.value = ChargeStatus.Cancelled
    }

    override suspend fun refreshCharge(chargeId: String) {
        refreshedIds += chargeId
    }

    override fun getCharge(chargeId: String): Charge? = charges[chargeId]

    override fun expiredCharges(): List<Charge> =
        charges.values.filter { statuses[it.id]?.value == ChargeStatus.Expired }

    fun emitStatus(
        chargeId: String,
        status: ChargeStatus,
    ) {
        statuses[chargeId]?.value = status
    }

    private companion object {
        const val EXPIRY_MS = 600_000L
    }
}
