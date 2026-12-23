package com.possatstack.app.di

import android.content.Context
import com.possatstack.app.BuildConfig
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.history.WalletHistory
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.breez.BreezAccess
import com.possatstack.app.wallet.lightning.breez.BreezConnector
import com.possatstack.app.wallet.lightning.breez.BreezExchangeRateProvider
import com.possatstack.app.wallet.lightning.breez.BreezHistory
import com.possatstack.app.wallet.lightning.breez.BreezLightningEngine
import com.possatstack.app.wallet.lightning.breez.BreezPayoutConnector
import com.possatstack.app.wallet.lightning.breez.BreezSettings
import com.possatstack.app.wallet.lightning.breez.BreezStablecoinConnector
import com.possatstack.app.wallet.lightning.breez.FiatRateSource
import com.possatstack.app.wallet.lightning.breez.SparkBreezConnector
import com.possatstack.app.wallet.payout.PayoutConnector
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LightningModule {
    @Binds
    @Singleton
    internal abstract fun bindWalletHistory(impl: BreezHistory): WalletHistory

    @Binds
    @Singleton
    internal abstract fun bindLightningEngine(impl: BreezLightningEngine): LightningEngine

    @Binds
    @Singleton
    internal abstract fun bindExchangeRateProvider(impl: BreezExchangeRateProvider): ExchangeRateProvider

    @Binds
    internal abstract fun bindFiatRateSource(impl: BreezLightningEngine): FiatRateSource

    @Binds
    internal abstract fun bindBreezAccess(impl: BreezLightningEngine): BreezAccess

    @Binds
    @Singleton
    internal abstract fun bindStablecoinConnector(impl: BreezStablecoinConnector): StablecoinConnector

    @Binds
    @Singleton
    internal abstract fun bindPayoutConnector(impl: BreezPayoutConnector): PayoutConnector

    @Binds
    internal abstract fun bindBreezConnector(impl: SparkBreezConnector): BreezConnector

    companion object {
        @Provides
        @Singleton
        internal fun provideBreezSettings(
            @ApplicationContext context: Context,
        ): BreezSettings =
            BreezSettings.of(
                network = BuildConfig.LIGHTNING_NETWORK,
                apiKey = BuildConfig.BREEZ_API_KEY,
                storageRoot = File(context.noBackupFilesDir, "breez"),
            )
    }
}
