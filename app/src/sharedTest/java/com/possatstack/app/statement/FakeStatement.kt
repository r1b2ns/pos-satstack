package com.possatstack.app.statement

import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.history.FakeWalletHistory
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.payment.ChargeRecordStore
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.fakeSendCoordinator
import java.time.ZoneId

fun fakeStatementRepository(
    history: FakeWalletHistory = FakeWalletHistory(),
    engine: FakeLightningEngine = FakeLightningEngine(),
    dollars: FakeStablecoinConnector = FakeStablecoinConnector(),
    charges: ChargeRecordStore = FakeChargeRecordStore(),
    sends: FakeSendRecordStore = FakeSendRecordStore(),
    payouts: FakePayoutRecordStore = FakePayoutRecordStore(),
    now: () -> Long = System::currentTimeMillis,
) = StatementRepository(
    history = history,
    engine = engine,
    dollars = dollars,
    charges = charges,
    sends = fakeSendCoordinator(engine, sends),
    payouts = fakePayoutCoordinator(store = payouts),
    settings = FakeStoreSettings(),
    now = now,
    zone = { ZoneId.of("America/Sao_Paulo") },
)
