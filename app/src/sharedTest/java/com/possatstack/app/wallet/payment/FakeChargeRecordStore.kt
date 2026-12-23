package com.possatstack.app.wallet.payment

class FakeChargeRecordStore : ChargeRecordStore {
    val records = mutableListOf<ChargeRecord>()
    var saveFailure: Exception? = null

    override suspend fun save(record: ChargeRecord) {
        saveFailure?.let { throw it }
        records += record
    }

    override suspend fun byInvoice(): Map<String, ChargeRecord> = records.associateBy { it.invoice }

    override suspend fun clear() {
        records.clear()
    }
}
