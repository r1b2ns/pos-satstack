package com.possatstack.app.wallet.payout

import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.send.SendCoordinator
import com.possatstack.app.wallet.send.fakeSendCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class FakeAutoPayoutRuleStore(var rule: AutoPayoutRule? = null) : AutoPayoutRuleStore {
    var saveFailure: Exception? = null

    override suspend fun save(rule: AutoPayoutRule) {
        saveFailure?.let { throw it }
        this.rule = rule
    }

    override suspend fun load(): AutoPayoutRule? = rule

    override suspend fun clear() {
        rule = null
    }
}

fun fakeAutoPayouts(
    connector: PayoutConnector = FakePayoutConnector(),
    payouts: PayoutCoordinator = fakePayoutCoordinator(),
    sends: SendCoordinator = fakeSendCoordinator(),
    dollars: StablecoinConnector = FakeStablecoinConnector(),
    engine: LightningEngine = FakeLightningEngine(),
    store: AutoPayoutRuleStore = FakeAutoPayoutRuleStore(),
    scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
    now: () -> Long = System::currentTimeMillis,
) = AutoPayouts(connector, payouts, sends, dollars, engine, store, scope, now)
