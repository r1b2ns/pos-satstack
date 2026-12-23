# Contributing to POS SatStack

Thanks for helping. Bug reports, translations, documentation and code are all welcome. This guide covers how to get the app running, how the code is organized and what a pull request needs.

By taking part you agree to follow the [Code of Conduct](CODE_OF_CONDUCT.md). Security issues should not be reported in public issues; see [SECURITY.md](SECURITY.md).

## Ways to help

- **Report a bug or ask for a feature.** Open an [issue](https://github.com/r1b2ns/pos-satstack/issues/new/choose) using one of the forms.
- **Pick up an issue.** Leave a comment before you start so work isn't duplicated.
- **Improve a translation.** The texts are in `app/src/main/res/values` (English) and `app/src/main/res/values-pt` (Portuguese). To add a language, copy the file to a new `values-xx` folder and keep placeholders such as `%1$s` as they are.

## Getting the app running

You need JDK 17 and Android SDK 35.

```bash
git clone https://github.com/r1b2ns/pos-satstack.git
cd pos-satstack
./gradlew :app:assembleDebug
```

Without any setting, the app uses `regtest`, a test network with no real money. The other settings are in the [README](README.md#build-from-source).

- **Use your own Breez API key** for mainnet, in `local.properties`. That file is git-ignored. Never commit a key.
- **Never test with a wallet you can't afford to lose.** Set `debug.applicationIdSuffix` to install your build next to another one.

## Project layout

Screens only know contracts, such as `LightningEngine` and `StablecoinConnector`. Each contract has a real implementation, bound in `di/`, and a fake one in `app/src/sharedTest`, used by the tests. The [README](README.md#architecture) lists the packages.

## Rules for code that moves money

- Never use floating point for money.
- Save the record of a payment **before** calling the network.
- When the result is unknown, wait and check. Never retry on your own.
- Charging must keep working when the dollar conversion is off, slow or failing.
- Never log a recovery phrase, an invoice or an API key.

## Tests

Every change in behavior needs tests. Use the fakes instead of the real network.

```bash
./gradlew :app:testDebugUnitTest
```

Check the style too. `./gradlew :app:ktlintFormat` fixes most problems.

```bash
./gradlew :app:ktlintCheck
```

GitHub runs both on every pull request, and also builds the debug and release versions. It needs no API key. Screen tests do not run there, so run them yourself when you change a screen.

Screen tests are in `app/src/androidTest`. **Do not run `connectedAndroidTest` on a device that holds a real wallet**: it uninstalls the app at the end, and the wallet goes with it. The [README](README.md#tests) explains the safe way.

## Pull requests

1. Fork the repository and create a branch from `main`.
2. Keep the change focused on one thing. Open an issue first for big changes or new dependencies.
3. Make sure the app builds, and the tests and the style check pass.
4. Write commit titles in English, in the imperative: `Show the fee before sending`.
5. Fill in the pull request template, including screenshots for screen changes. Use sample data only, never a real wallet.

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
