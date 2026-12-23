# POS SatStack

A point of sale for Android that receives Bitcoin over **Lightning**. The merchant types the price in reais, the customer scans a QR code with any Lightning wallet, and the payment arrives in seconds. Keeping the money in digital dollars is optional and starts turned off.

> **Status: in development.** There is no signed release yet. On mainnet the app moves real money: test with small amounts.

## How it works

- **The wallet belongs to the merchant.** The keys are created and kept on the device. There is no account, no sign-up and no server of ours.
- **No node to run.** Lightning comes from the [Breez SDK](https://sdk-doc-spark.breez.technology/) (Spark implementation), embedded in the app.
- **Conversion is optional.** If it is off, slow or failing, charging keeps working.
- **Never pays twice.** When the result of a payment is unknown, the app waits and checks. It does not retry on its own.

## Features

| Area | What it does |
|---|---|
| Charge | Price in reais, invoice valid for 10 minutes, payment detected even if it arrives late |
| Sales | Sales of the day, details of each sale, refunds |
| Send | Pays Lightning invoices and Lightning addresses, showing the fee first |
| Dollars (optional) | Turns each sale into USDB, a dollar token on Spark, through Stable Balance |
| Withdraw (optional) | Sends the dollars as USDT or USDC to an address on another network, by hand or automatically |
| Statement | Every movement of the wallet, with totals checked against the balance |
| Backup | 12-word recovery phrase, confirmed with a short quiz |

The interface is available in Portuguese and English.

### On-chain is unplugged for now

The app started as an on-chain wallet. Those screens, the background sync, the notifications and the NFC permission were removed, and the app makes no on-chain network calls.

`BdkOnChainEngine` stays because it creates, stores and restores the recovery phrase that Lightning uses. The chain backends, the PSBT signers and TAPSIGNER support stay in `wallet/chain` and `wallet/signer`, with their tests, but no screen reaches them. See [docs/architecture.md](docs/architecture.md) for how that part was wired.

## Build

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

Never commit the API key. It ends up inside the APK, so treat a build that contains it accordingly.

## Tests

```bash
./gradlew :app:testDebugUnitTest
```

Unit tests use fake engines: no network and no money. Screen tests live in `app/src/androidTest`.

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

## Security

- The recovery phrase is encrypted with AES-256-GCM under a key kept in the Android Keystore (StrongBox when available).
- The screens that show or restore the phrase block screenshots and screen recording.
- Sending and withdrawing ask for the device unlock.
- `allowBackup="false"` and the extraction rules keep wallet data out of cloud backup and device transfer.
- Logs exist only in debug builds.
- Lightning balances depend on Spark and Breez being available. USDB depends on its issuer.

Uninstalling the app or clearing its data deletes the wallet. Only the recovery phrase brings the money back.

## License

MIT. See [LICENSE](LICENSE).
