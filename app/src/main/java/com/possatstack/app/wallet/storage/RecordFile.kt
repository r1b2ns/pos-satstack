package com.possatstack.app.wallet.storage

import com.possatstack.app.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal class RecordFile<T>(private val file: File, serializer: KSerializer<T>) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(serializer)
    private var cached: List<T>? = null

    suspend fun update(change: (List<T>) -> List<T>) =
        locked {
            val records = change(load())
            write(json.encodeToString(listSerializer, records))
            cached = records
        }

    suspend fun all(): List<T> = locked { load() }

    suspend fun clear() =
        locked {
            if (file.exists() && !file.delete()) throw IOException("Could not delete ${file.name}")
            cached = emptyList()
        }

    private suspend fun <R> locked(block: () -> R): R = mutex.withLock { withContext(Dispatchers.IO) { block() } }

    private fun load(): List<T> = cached ?: read().also { cached = it }

    private fun read(): List<T> {
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString(listSerializer, file.readText())
        } catch (exception: SerializationException) {
            AppLogger.warning(TAG, "${file.name} is unreadable, setting it aside: ${exception.javaClass.simpleName}")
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
        const val TAG = "RecordFile"
    }
}
