package com.possatstack.app.wallet.payout

import android.content.Context
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.storage.RecordFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class PayoutDestination(val address: String, val network: PayoutNetwork, val asset: PayoutAsset)

@Serializable
data class AutoPayoutRule(
    val address: String,
    val network: PayoutNetwork,
    val asset: PayoutAsset,
    val thresholdMicros: Long,
    val createdAtEpochMs: Long,
) {
    val threshold: DollarAmount
        get() = DollarAmount(thresholdMicros)

    val destination: PayoutDestination
        get() = PayoutDestination(address, network, asset)
}

interface AutoPayoutRuleStore {
    suspend fun save(rule: AutoPayoutRule)

    suspend fun load(): AutoPayoutRule?

    suspend fun clear()
}

@Singleton
class FileAutoPayoutRuleStore internal constructor(file: File) : AutoPayoutRuleStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.noBackupFilesDir, FILE_NAME))

    private val rules = RecordFile(file, AutoPayoutRule.serializer())

    override suspend fun save(rule: AutoPayoutRule) = rules.update { listOf(rule) }

    override suspend fun load(): AutoPayoutRule? = rules.all().singleOrNull()

    override suspend fun clear() = rules.clear()

    private companion object {
        const val FILE_NAME = "auto_payout_rule.json"
    }
}
