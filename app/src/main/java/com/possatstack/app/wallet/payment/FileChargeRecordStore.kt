package com.possatstack.app.wallet.payment

import android.content.Context
import com.possatstack.app.util.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileChargeRecordStore internal constructor(
    private val file: File,
) : ChargeRecordStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.noBackupFilesDir, FILE_NAME))

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(ChargeRecord.serializer())
    private var cached: List<ChargeRecord>? = null

    override suspend fun save(record: ChargeRecord) =
        locked {
            val oldest = record.createdAtEpochMs - RETENTION_MS
            val records = load().filter { it.createdAtEpochMs >= oldest && it.invoice != record.invoice } + record
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(serializer, records))
            if (!temporary.renameTo(file)) throw IOException("Could not replace ${file.name}")
            cached = records
        }

    override suspend fun byInvoice(): Map<String, ChargeRecord> = locked { load().associateBy { it.invoice } }

    override suspend fun clear() =
        locked {
            file.delete()
            cached = emptyList()
        }

    private suspend fun <T> locked(block: () -> T): T = mutex.withLock { withContext(Dispatchers.IO) { block() } }

    private fun load(): List<ChargeRecord> = cached ?: read().also { cached = it }

    private fun read(): List<ChargeRecord> =
        try {
            if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList()
        } catch (exception: SerializationException) {
            AppLogger.warning(TAG, "Charge records are unreadable, starting over: ${exception.javaClass.simpleName}")
            emptyList()
        }

    private companion object {
        const val TAG = "FileChargeRecordStore"
        const val FILE_NAME = "charge_records.json"
        const val RETENTION_MS = 7 * 24 * 60 * 60 * 1_000L
    }
}
