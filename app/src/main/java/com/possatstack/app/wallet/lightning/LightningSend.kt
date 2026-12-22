package com.possatstack.app.wallet.lightning

sealed interface SendTarget {
    val description: String?

    data class Invoice(
        val bolt11: String,
        val amountSats: Long?,
        override val description: String?,
        val expiresAtEpochMs: Long,
    ) : SendTarget

    data class Address(
        val input: String,
        val name: String,
        val domain: String,
        val minSats: Long,
        val maxSats: Long,
        override val description: String? = null,
    ) : SendTarget
}

interface SendQuote {
    val invoice: String
    val amountSats: Long
    val feeSats: Long
    val expiresAtEpochMs: Long

    val totalSats: Long
        get() = amountSats + feeSats
}

enum class SendStatus { PENDING, SENT, FAILED }

data class SendState(val status: SendStatus, val feeSats: Long? = null)

data class SentPayment(
    val id: String,
    val invoice: String?,
    val amountSats: Long,
    val feeSats: Long,
    val status: SendStatus,
    val description: String?,
    val atEpochMs: Long,
)

enum class UnsupportedKind { ON_CHAIN, SPARK, BOLT12, UNKNOWN }
