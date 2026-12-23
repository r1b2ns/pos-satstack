package com.possatstack.app.ui.settings

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.store.StoreProfile
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.rate.CurrencyCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val settings = FakeStoreSettings()
    private val engine = FakeLightningEngine()
    private val viewModel = SettingsViewModel(settings, engine, FakeStablecoinConnector())

    @Test
    fun `saves the store name without extra spaces`() {
        assertTrue(viewModel.saveStore("  Padaria da Esquina "))
        assertEquals(StoreProfile("Padaria da Esquina", CurrencyCode.USD), viewModel.profile.value)
    }

    @Test
    fun `limits the name and refuses a blank one`() {
        assertFalse(viewModel.saveStore("   "))
        assertNull(viewModel.profile.value)
        viewModel.saveStore("a".repeat(60))
        assertEquals(40, viewModel.profile.value?.name?.length)
    }

    @Test
    fun `confirming the backup is remembered`() {
        viewModel.confirmBackup()
        assertTrue(settings.isBackupConfirmed.value)
    }

    @Test
    fun `restarts an unavailable engine`() =
        runTest {
            engine.forceUnavailable(LightningUnavailableReason.INVALID_API_KEY)
            viewModel.restartEngine()
            advanceUntilIdle()
            assertEquals(LightningEngineState.Ready, viewModel.engineState.value)
            assertEquals(listOf("start"), engine.lifecycleCalls)
        }
}
