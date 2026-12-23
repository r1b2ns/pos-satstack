package com.possatstack.app.wallet.payout

import android.content.Context
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.storage.RecordFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class PayoutFailure { INSUFFICIENT_FUNDS, QUOTE_EXPIRED, TOO_SMALL, ROUTE_UNAVAILABLE, OFFLINE, NOT_SENT }

@Serializable
data class PayoutRecord(
    val id: String,
    val reference: String,
    val address: String,
    val network: PayoutNetwork,
    val asset: PayoutAsset,
    val source: PayoutSource,
    val amountIn: Long,
    val receivesMicros: Long,
    val costMicros: Long,
    val dollarsBeforeMicros: Long,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val expiresAtEpochMs: Long,
    val status: PayoutStatus = PayoutStatus.PENDING,
    val failure: PayoutFailure? = null,
    val deliveredMicros: Long? = null,
    val transaction: String? = null,
    val isAutomatic: Boolean = false,
) {
    val receives: DollarAmount
        get() = DollarAmount(deliveredMicros ?: receivesMicros)

    val cost: DollarAmount
        get() = DollarAmount(costMicros)
}

interface PayoutRecordStore {
    suspend fun save(record: PayoutRecord)

    suspend fun all(): List<PayoutRecord>

    suspend fun clear()
}

@Singleton
class FilePayoutRecordStore internal constructor(file: File) : PayoutRecordStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.noBackupFilesDir, FILE_NAME))

    private val records = RecordFile(file, PayoutRecord.serializer())

    override suspend fun save(record: PayoutRecord) {
        records.update { known -> known.filter { it.id != record.id } + record }
    }

    override suspend fun all(): List<PayoutRecord> = records.all()

    override suspend fun clear() = records.clear()

    private companion object {
        const val FILE_NAME = "payout_records.json"
    }
}
