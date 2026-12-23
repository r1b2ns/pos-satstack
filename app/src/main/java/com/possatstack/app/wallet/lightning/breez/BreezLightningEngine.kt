package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.Rate
import breez_sdk_spark.SdkEvent
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningInvoice
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.SendQuote
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.SentPayment
import com.possatstack.app.wallet.signer.SignerSecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class BreezLightningEngine(
    private val secretStore: SignerSecretStore,
    private val connector: BreezConnector,
    private val settings: BreezSettings,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) : LightningEngine, FiatRateSource, BreezAccess {
    @Inject
    constructor(
        secretStore: SignerSecretStore,
        connector: BreezConnector,
        settings: BreezSettings,
    ) : this(
        secretStore = secretStore,
        connector = connector,
        settings = settings,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    private val _state = MutableStateFlow<LightningEngineState>(LightningEngineState.Stopped)
    override val state: StateFlow<LightningEngineState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<LightningEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val events: SharedFlow<LightningEvent> = _events.asSharedFlow()

    private val _sdkEvents = MutableSharedFlow<SdkEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val sdkEvents: SharedFlow<SdkEvent> = _sdkEvents.asSharedFlow()

    private val _lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)
    override val lastSyncedAtEpochMs: StateFlow<Long?> = _lastSyncedAtEpochMs.asStateFlow()

    private val lifecycle = Mutex()
    private var connectJob: Job? = null

    @Volatile
    private var disconnectJob: Job? = null

    @Volatile
    private var session: BreezSession? = null

    override suspend fun start() {
        lifecycle.withLock {
            if (session != null || connectJob?.isActive == true) return
            _state.value = LightningEngineState.Starting
            connectJob = scope.launch { connectUntilReady() }
        }
    }

    override suspend fun stop() {
        lifecycle.withLock { shutDown() }
    }

    override suspend fun wipe() {
        lifecycle.withLock {
            shutDown()
            deleteStorage()
            disconnectJob?.takeIf { it.isActive }?.let { pending ->
                disconnectJob =
                    scope.launch {
                        pending.join()
                        deleteStorage()
                    }
            }
        }
    }

    override suspend fun createInvoice(
        amountSats: Long,
        memo: String?,
        expirySeconds: Int,
    ): LightningInvoice {
        require(amountSats > 0) { "amountSats must be > 0" }
        require(expirySeconds > 0) { "expirySeconds must be > 0" }
        val requestedAt = now()
        val bolt11 = withSession { it.createInvoice(amountSats, memo, expirySeconds) }
        return LightningInvoice(bolt11, amountSats, requestedAt + expirySeconds * 1_000L)
    }

    override suspend fun balanceSats(): Long = withSession { it.balanceSats() }

    override suspend fun receivedSince(epochMs: Long): List<LightningPayment> =
        withSession { it.receivedSince(epochMs.coerceAtLeast(0) / 1_000L) }
            .mapNotNull(BreezEventMapper::toLightningPayment)

    override suspend fun readRequest(text: String): SendTarget = withSender { it.read(text) }

    override suspend fun quoteSend(
        target: SendTarget,
        amountSats: Long,
        feeIncluded: Boolean,
        dollars: DollarAmount?,
    ): SendQuote {
        require(amountSats > 0) { "amountSats must be > 0" }
        return withSender { it.quote(target, amountSats, feeIncluded, dollars) }
    }

    override suspend fun send(
        quote: SendQuote,
        id: String,
    ): SendState {
        require(quote is BreezSendQuote) { "quote must come from this engine" }
        if (session == null) throw WalletError.SendRejected(WalletError.LightningUnavailable(currentReason()))
        return withSender { it.send(quote, id) }
    }

    override suspend fun findSend(
        id: String?,
        invoice: String,
    ): SendState? = withSender { it.find(id, invoice) }

    override suspend fun sentPayments(): List<SentPayment> =
        withSession { it.sent(SENT_LIMIT) }.mapNotNull(BreezEventMapper::toSentPayment)

    override suspend fun fiatRates(): List<Rate> = withSession { it.fiatRates() }

    private suspend fun connectUntilReady() {
        while (true) {
            val reason = tryConnect() ?: return
            _state.value = LightningEngineState.Unavailable(reason)
            if (reason == LightningUnavailableReason.NO_WALLET ||
                reason == LightningUnavailableReason.INVALID_API_KEY
            ) {
                return
            }
            delay(RETRY_DELAY_MS)
        }
    }

    private suspend fun tryConnect(): LightningUnavailableReason? =
        try {
            if (!secretStore.hasMnemonic()) {
                LightningUnavailableReason.NO_WALLET
            } else {
                val connected = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { connect() }
                if (connected == null) {
                    AppLogger.warning(TAG, "Lightning connection timed out")
                    LightningUnavailableReason.NO_NETWORK
                } else {
                    session = connected
                    _state.value = LightningEngineState.Ready
                    AppLogger.info(TAG, "Lightning ready on ${settings.network}")
                    null
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Lightning connection failed: ${exception.describeWithout(settings.apiKey)}")
            exception.unavailableReason()
        }

    private suspend fun connect(): BreezSession {
        disconnectJob?.join()
        val mnemonic = secretStore.readMnemonic()
        return try {
            connector.connect(settings, mnemonic, ::onSdkEvent)
        } finally {
            mnemonic.fill(Char(0))
        }
    }

    private suspend fun onSdkEvent(event: SdkEvent) {
        _sdkEvents.tryEmit(event)
        try {
            val lightningEvent = BreezEventMapper.toLightningEvent(event) ?: return
            if (lightningEvent == LightningEvent.Synced) _lastSyncedAtEpochMs.value = now()
            _events.emit(lightningEvent)
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Dropped Lightning event: ${exception.javaClass.simpleName}")
        }
    }

    private suspend fun shutDown() {
        connectJob?.cancelAndJoin()
        connectJob = null
        val current = session
        session = null
        _lastSyncedAtEpochMs.value = null
        _state.value = LightningEngineState.Stopped
        if (current != null) disconnectJob = scope.launch { disconnect(current) }
        withTimeoutOrNull(DISCONNECT_TIMEOUT_MS) { disconnectJob?.join() }
        if (disconnectJob?.isActive == true) {
            AppLogger.warning(TAG, "Lightning is still disconnecting in the background")
        }
    }

    private suspend fun disconnect(session: BreezSession) {
        try {
            session.disconnect()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Lightning disconnect failed: ${exception.describeWithout(settings.apiKey)}")
        }
    }

    private fun deleteStorage() {
        if (!settings.storageRoot.deleteRecursively()) {
            AppLogger.warning(TAG, "Could not delete every Lightning storage file")
        }
    }

    override suspend fun <T> useSession(block: suspend (BreezSession) -> T): T = withSession(block)

    private suspend fun <T> withSender(block: suspend (BreezSender) -> T): T =
        withSession { block(BreezSender(it, settings.network)) }

    private suspend fun <T> withSession(block: suspend (BreezSession) -> T): T {
        val current = session ?: throw WalletError.LightningUnavailable(currentReason())
        return try {
            block(current)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Lightning call failed: ${exception.describeWithout(settings.apiKey)}")
            throw exception.toLightningError()
        }
    }

    private fun currentReason(): LightningUnavailableReason =
        (_state.value as? LightningEngineState.Unavailable)?.reason ?: LightningUnavailableReason.NOT_STARTED

    private companion object {
        const val TAG = "BreezLightningEngine"
        const val EVENT_BUFFER = 64
        const val SENT_LIMIT = 100
        const val RETRY_DELAY_MS = 15_000L
        const val CONNECT_TIMEOUT_MS = 60_000L
        const val DISCONNECT_TIMEOUT_MS = 5_000L
    }
}
