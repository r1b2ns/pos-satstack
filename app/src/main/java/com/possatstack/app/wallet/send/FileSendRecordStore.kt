package com.possatstack.app.wallet.send

import android.content.Context
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.lightning.SendStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileSendRecordStore internal constructor(
    private val file: File,
) : SendRecordStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.noBackupFilesDir, FILE_NAME))

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SendRecord.serializer())
    private var cached: List<SendRecord>? = null

    override suspend fun save(record: SendRecord) =
        locked {
            val oldest = record.updatedAtEpochMs - RETENTION_MS
            val records =
                load().filter {
                    it.id != record.id && (it.status == SendStatus.PENDING || it.createdAtEpochMs >= oldest)
                } + record
            write(json.encodeToString(serializer, records))
            cached = records
        }

    override suspend fun all(): List<SendRecord> = locked { load() }

    override suspend fun clear() =
        locked {
            if (file.exists() && !file.delete()) throw IOException("Could not delete ${file.name}")
            cached = emptyList()
        }

    private suspend fun <T> locked(block: () -> T): T = mutex.withLock { withContext(Dispatchers.IO) { block() } }

    private fun load(): List<SendRecord> = cached ?: read().also { cached = it }

    private fun read(): List<SendRecord> {
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (exception: SerializationException) {
            AppLogger.warning(TAG, "Send records are unreadable, setting them aside: ${exception.javaClass.simpleName}")
            val aside = File(file.path + ".unreadable")
            if (!file.renameTo(aside)) throw IOException("Could not set ${file.name} aside", exception)
            emptyList()
        }
    }

    private fun write(text: String) {
        val temporary = File(file.path + ".tmp")
        FileOutputStream(temporary).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        if (!temporary.renameTo(file)) throw IOException("Could not replace ${file.name}")
    }

    private companion object {
        const val TAG = "FileSendRecordStore"
        const val FILE_NAME = "send_records.json"
        const val RETENTION_MS = 180 * 24 * 60 * 60 * 1_000L
    }
}
