package com.possatstack.app.wallet.send

import com.possatstack.app.wallet.lightning.SendStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileSendRecordStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { folder.root.resolve("sends.json") }
    private val halfYear = 180 * 24 * 60 * 60 * 1_000L

    @Test
    fun `records survive a restart and an update replaces the old one`() =
        runTest {
            val pending = sendRecord("a", SendStatus.PENDING, minorUnits = 500L, refundOf = "sale")
            FileSendRecordStore(file).save(pending)
            assertEquals(listOf(pending), FileSendRecordStore(file).all())
            val sent = pending.copy(status = SendStatus.SENT)
            FileSendRecordStore(file).save(sent)
            assertEquals(listOf(sent), FileSendRecordStore(file).all())
        }

    @Test
    fun `old records leave, except the ones without a result`() =
        runTest {
            val store = FileSendRecordStore(file)
            store.save(sendRecord("pending", SendStatus.PENDING))
            store.save(sendRecord("sent", SendStatus.SENT))
            store.save(sendRecord("new", SendStatus.PENDING, createdAt = halfYear + 1))
            assertEquals(listOf("pending", "new"), store.all().map { it.id })
        }

    @Test
    fun `an unreadable file is set aside instead of overwritten`() =
        runTest {
            file.writeText("{broken")
            val store = FileSendRecordStore(file)
            assertTrue(store.all().isEmpty())
            store.save(sendRecord("a", SendStatus.PENDING))
            assertEquals("{broken", folder.root.resolve("sends.json.unreadable").readText())
            assertEquals(1, FileSendRecordStore(file).all().size)
        }

    @Test
    fun `clear removes the file`() =
        runTest {
            val store = FileSendRecordStore(file)
            store.save(sendRecord("a", SendStatus.SENT))
            store.clear()
            assertFalse(file.exists())
            assertTrue(store.all().isEmpty())
        }
}
