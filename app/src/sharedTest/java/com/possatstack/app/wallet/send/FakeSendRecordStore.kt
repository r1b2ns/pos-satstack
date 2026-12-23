package com.possatstack.app.wallet.send

import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payment.ChargeRecordStore
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class FakeSendRecordStore : SendRecordStore {
    val records = mutableListOf<SendRecord>()
    var saveFailure: Exception? = null

    override suspend fun save(record: SendRecord) {
        saveFailure?.let { throw it }
        records.removeAll { it.id == record.id }
        records += record
    }

    override suspend fun all(): List<SendRecord> = records.toList()

    override suspend fun clear() = records.clear()
}

fun fakeSendCoordinator(
    engine: FakeLightningEngine = FakeLightningEngine(),
    store: SendRecordStore = FakeSendRecordStore(),
    charges: ChargeRecordStore = FakeChargeRecordStore(),
    scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
    now: () -> Long = System::currentTimeMillis,
): SendCoordinator {
    var count = 0
    return SendCoordinator(engine, store, charges, scope, now) { "send-${++count}" }
}

fun sendRecord(
    id: String,
    status: SendStatus,
    invoice: String = "lnbc-$id",
    createdAt: Long = 0L,
    minorUnits: Long? = null,
    refundOf: String? = null,
) = SendRecord(
    id = id,
    invoice = invoice,
    input = invoice,
    recipient = null,
    description = null,
    amountSats = 100L,
    feeSats = 3L,
    createdAtEpochMs = createdAt,
    updatedAtEpochMs = createdAt,
    status = status,
    minorUnits = minorUnits,
    currency = minorUnits?.let { "USD" },
    refundOf = refundOf,
)
