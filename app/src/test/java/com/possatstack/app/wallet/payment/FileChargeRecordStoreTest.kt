package com.possatstack.app.wallet.payment

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileChargeRecordStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { folder.root.resolve("records.json") }

    private fun record(
        invoice: String,
        createdAt: Long = 0L,
    ) = ChargeRecord(invoice, 500L, "USD", "255470.0893", "Breez", createdAt, createdAt)

    @Test
    fun `records survive a restart of the app`() =
        runTest {
            FileChargeRecordStore(file).save(record("lnbc1"))
            FileChargeRecordStore(file).save(record("lnbc2"))
            assertEquals(setOf("lnbc1", "lnbc2"), FileChargeRecordStore(file).byInvoice().keys)
            assertEquals(record("lnbc1"), FileChargeRecordStore(file).byInvoice()["lnbc1"])
        }

    @Test
    fun `drops records older than a week`() =
        runTest {
            val store = FileChargeRecordStore(file)
            val week = 7 * 24 * 60 * 60 * 1_000L
            store.save(record("old", createdAt = 0L))
            store.save(record("edge", createdAt = 1L))
            store.save(record("new", createdAt = week + 1))
            assertEquals(setOf("edge", "new"), store.byInvoice().keys)
        }

    @Test
    fun `an unreadable file starts over`() =
        runTest {
            file.writeText("{broken")
            val store = FileChargeRecordStore(file)
            assertTrue(store.byInvoice().isEmpty())
            store.save(record("lnbc1"))
            assertEquals(setOf("lnbc1"), FileChargeRecordStore(file).byInvoice().keys)
        }

    @Test
    fun `clear removes the file`() =
        runTest {
            val store = FileChargeRecordStore(file)
            store.save(record("lnbc1"))
            store.clear()
            assertFalse(file.exists())
            assertTrue(store.byInvoice().isEmpty())
        }
}
