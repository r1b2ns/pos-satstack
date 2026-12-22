package com.possatstack.app.wallet.lightning

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface LightningEngine {
    val state: StateFlow<LightningEngineState>
    val events: SharedFlow<LightningEvent>
    val lastSyncedAtEpochMs: StateFlow<Long?>

    suspend fun start()

    suspend fun stop()

    suspend fun createInvoice(
        amountSats: Long,
        memo: String?,
        expirySeconds: Int,
    ): LightningInvoice

    suspend fun balanceSats(): Long

    suspend fun receivedSince(epochMs: Long): List<LightningPayment>

    suspend fun readRequest(text: String): SendTarget

    suspend fun quoteSend(
        target: SendTarget,
        amountSats: Long,
        feeIncluded: Boolean,
    ): SendQuote

    suspend fun send(
        quote: SendQuote,
        id: String,
    ): SendState

    suspend fun findSend(
        id: String?,
        invoice: String,
    ): SendState?

    suspend fun sentPayments(): List<SentPayment>

    suspend fun wipe()
}
