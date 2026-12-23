<h1 align="center">Marchavo</h1>

<p align="center">
  A free, open-source <b>Bitcoin point of sale for Android</b>, made for small merchants.<br />
  Customers pay over the <b>Lightning Network</b>, and the value can be kept in <b>dollars</b>, converted automatically.
</p>

<p align="center"><sub>Formerly POS SatStack. The repository and the application ID keep the old name for now.</sub></p>

<p align="center">
  <a href="https://github.com/r1b2ns/pos-satstack/actions/workflows/ci.yml"><img src="https://github.com/r1b2ns/pos-satstack/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84" alt="Android 8.0 or newer" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF" alt="Kotlin and Jetpack Compose" />
  <img src="https://img.shields.io/badge/Bitcoin-Lightning-F7931A" alt="Bitcoin Lightning Network" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-green" alt="MIT license" /></a>
</p>

<p align="center">
  <img src=".github/assets/social-preview.png" alt="Marchavo: open-source Lightning point of sale for Android. Accept Bitcoin at your shop and keep the value in dollars" />
</p>

<p align="center">
  <img src=".github/assets/demo.gif" width="300" alt="Marchavo demo: type the price, show the QR code, get paid and keep the value in dollars" />
</p>

> **Status: in development.** There is no signed release yet. On mainnet the app moves real money: test with small amounts. Receiving, sending and converting to dollars have been tried with real money. Paying from the dollar balance, withdrawing and converting back to bitcoin have not.

## Why Marchavo

Accepting Bitcoin is attractive for a small shop: payments arrive in seconds, from customers anywhere in the world. The problem comes after the sale. If the price drops before the merchant uses the money, the profit on that sale can disappear.

Marchavo takes care of both parts:

- **Simple to charge.** A keypad, a price in dollars and a QR code that any Lightning wallet can pay.
- **Automatic dollars.** Turn on "Keep in dollars" once, and the app converts the sales that follow. Nothing to trade by hand.
- **Your money stays yours.** The wallet is self-custodial and created on your device. There is no account, no sign-up and no server of ours.
- **No extra fee from us.** You pay only the network and exchange costs.
- **No node to run.** Lightning comes built in, through the [Breez SDK](https://sdk-doc-spark.breez.technology/) (Spark implementation).
- **Open source, MIT-licensed.** Read the code, build it yourself, or send a fix.

## How the dollar conversion works

1. In Settings, open **Keep in dollars**. The app asks you to back up the recovery phrase and to have a screen lock.
2. It shows how much will be converted and the estimated result. You confirm with the device unlock.
3. From then on, each payment arrives in bitcoin and is exchanged for **USDB**, a dollar token on Spark, in the same wallet.
4. When you want, withdraw as USDT or USDC to an address on another network, by hand or automatically.

The option **starts turned off**, because it moves money and depends on outside companies. If the exchange is slow or fails, you keep charging and the sales stay in bitcoin until it works again.

### What it does not protect you from

Converting greatly reduces the exposure to the bitcoin price. It does not remove every risk:

- **Before the exchange, the value still moves.** The bitcoin amount is fixed when the QR code is created, which is valid for 10 minutes, and the exchange happens after the payment, while the app is open.
- **Small sales wait.** Below a minimum, about US$ 0.80 when measured in December 2026, sales stay in bitcoin until they add up to it.
- **The exchange has a cost**, typically 0.3% to 0.5%. Withdrawing has its own cost, shown before you confirm.
- **It follows the dollar, not your local currency.** If the dollar falls against it, your balance is worth less at home.
- **USDB depends on its issuer**, which can freeze balances. Lightning balances and the exchange depend on Spark and Breez being available.

## Features

| Area | What it does |
|---|---|
| Charge | Price in dollars, invoice valid for 10 minutes, payment detected even if it arrives late |
| Keep in dollars | Exchanges sales for USDB automatically, through Stable Balance |
| Withdraw | Sends the balance as USDT or USDC to another network, by hand or when the dollars reach a chosen amount |
| Sales | Sales of the day, details of each sale, refunds |
| Statement | Every movement of the wallet, including conversions, with totals checked against the balance |
| Send | Pays Lightning invoices and Lightning addresses, showing the fee first |
| Backup | 12-word recovery phrase, confirmed with a short quiz |

When the result of a payment is unknown, the app waits and checks. It does not retry on its own, to avoid paying twice.

## Security

- The recovery phrase is encrypted with AES-256-GCM under a key kept in the Android Keystore (StrongBox when available).
- The screens that show or restore the phrase block screenshots and screen recording.
- Sending, withdrawing and changing the dollar option ask for the device unlock. Automatic withdrawals ask only when you turn them on.
- `allowBackup="false"` and the extraction rules keep wallet data out of cloud backup and device transfer.
- Logs exist only in debug builds.

**Uninstalling the app or clearing its data deletes the wallet.** Only the recovery phrase brings the money back, and nobody can recover it for you.

## Build from source

Requirements: JDK 17, Android SDK 35, and a device or emulator with Android 8.0 (API 26) or newer.

Settings are read from `local.properties`, which is not committed, or from environment variables:

| `local.properties` | Environment | Use |
|---|---|---|
| `breez.apiKey` | `BREEZ_API_KEY` | Required on mainnet. Free, [requested from Breez](https://breez.technology/request-api-key/#contact-us-form-sdk) |
| `lightning.network` | `LIGHTNING_NETWORK` | `regtest` (default) or `mainnet` |
| `debug.applicationIdSuffix` | `DEBUG_APPLICATION_ID_SUFFIX` | Installs a debug build next to another one |
| `abi.filters` | `ABI_FILTERS` | Smaller APK, for example `arm64-v8a` |

```bash
./gradlew :app:assembleDebug
```

Use your own API key and never commit it.

## Tests

```bash
./gradlew :app:testDebugUnitTest
```

Unit tests use fake engines: no network and no money. GitHub runs them on every pull request, together with the style check and the debug and release builds. Screen tests live in `app/src/androidTest`.

**Do not run `connectedAndroidTest` on a device that holds a real wallet.** It uninstalls the app at the end, and the wallet goes with it. Use a different `debug.applicationIdSuffix`, install with `adb install -r` and run the tests with `adb shell am instrument`. Classes ending in `ManualTest` talk to the real network.

## Architecture

Kotlin, Jetpack Compose, Hilt and typed Navigation routes. Screens only know contracts; each implementation is bound in `di/`.

```mermaid
flowchart TD
    UI[Compose screens and ViewModels] --> PO[PaymentOrchestrator]
    UI --> SR[SalesRepository]
    UI --> ST[Statement]
    UI --> SC[SendCoordinator]
    UI --> PC[PayoutCoordinator and AutoPayouts]
    UI --> SB[StablecoinConnector]
    PO --> LE[LightningEngine]
    SR --> LE
    SC --> LE
    ST --> WH[WalletHistory]
    PC --> PN[PayoutConnector]
    LE --> BZ[Breez SDK / Spark]
    WH --> BZ
    SB --> BZ
    PN --> BZ
```

| Package | Content |
|---|---|
| `ui/` | One folder per screen group |
| `sales/`, `statement/` | What the Sales and Statement tabs show |
| `store/` | Store name, currency and backup state |
| `wallet/lightning/` | `LightningEngine` and its Breez implementation |
| `wallet/payment/` | Charges and their status |
| `wallet/send/`, `wallet/payout/`, `wallet/dollar/` | Sending, withdrawing and keeping dollars |
| `wallet/rate/` | Exchange rate and conversion to sats |
| `wallet/bitcoin/` | Creates and restores the recovery phrase |
| `wallet/chain/`, `wallet/signer/` | Dormant on-chain code, plus the encrypted phrase storage |

### On-chain is unplugged for now

The app started as an on-chain wallet. Those screens, the background sync, the notifications and the NFC permission were removed, and the app makes no on-chain network calls.

`BdkOnChainEngine` stays because it creates, stores and restores the recovery phrase that Lightning uses. The chain backends, the PSBT signers and TAPSIGNER support stay in `wallet/chain` and `wallet/signer`, with their tests, but no screen reaches them. See [docs/architecture.md](docs/architecture.md) for how that part was wired.

## Roadmap

- **Other currencies**: typing prices and reading the balance in your local currency. For now, the app shows only dollars.
- **Cashier mode**: staff who can charge but not send money.
- **Signed releases**: an APK ready to install.
- **On-chain**: back as a secondary option.

Ideas and planned work live in [issues](https://github.com/r1b2ns/pos-satstack/issues).

## Contributing

Contributions are welcome, from fixing a typo in a translation to a new feature. Start with [CONTRIBUTING.md](CONTRIBUTING.md), follow the [Code of Conduct](CODE_OF_CONDUCT.md), and report security issues privately as described in [SECURITY.md](SECURITY.md).

## License

Marchavo is released under the MIT License. See [LICENSE](LICENSE).

Marchavo is an independent project and is not affiliated with or endorsed by Breez, Spark or the issuers of USDB, USDT and USDC.
