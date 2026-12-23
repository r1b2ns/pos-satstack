package com.possatstack.app.wallet.send

import android.content.Context
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.storage.RecordFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileSendRecordStore internal constructor(file: File) : SendRecordStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.noBackupFilesDir, FILE_NAME))

    private val records = RecordFile(file, SendRecord.serializer())

    override suspend fun save(record: SendRecord) {
        val oldest = record.updatedAtEpochMs - RETENTION_MS
        records.update { known ->
            known.filter {
                it.id != record.id && (it.status == SendStatus.PENDING || it.createdAtEpochMs >= oldest)
            } + record
        }
    }

    override suspend fun all(): List<SendRecord> = records.all()

    override suspend fun clear() = records.clear()

    private companion object {
        const val FILE_NAME = "send_records.json"
        const val RETENTION_MS = 180 * 24 * 60 * 60 * 1_000L
    }
}
