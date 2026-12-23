# Security Policy

POS SatStack holds the keys of a wallet with real money, so security reports are taken seriously.

## Reporting a vulnerability

**Please don't open a public issue.** Report it privately through GitHub instead:

1. Go to the [Security tab](https://github.com/r1b2ns/pos-satstack/security) of this repository.
2. Click **Report a vulnerability** (or open the [private report form](https://github.com/r1b2ns/pos-satstack/security/advisories/new) directly).
3. Describe the issue, the affected version or commit, and the steps to reproduce it.

Never include a recovery phrase or an API key in a report. Once the issue is confirmed, a fix is prepared in private and then disclosed in a security advisory that credits you, unless you'd rather stay anonymous.

## Supported versions

There is no signed release yet. Fixes go into `main`, and only the latest commit is supported.

## Scope

Examples of what is in scope:

- The recovery phrase leaving the device, or being written without encryption.
- Money leaving the wallet without the device unlock, except for automatic withdrawals that were turned on.
- A payment, refund or withdrawal made twice, or shown as done when it is not.
- Ways for another app, a QR code or a Lightning address to change the amount or the destination that was reviewed.
- Secrets in logs, backups or screenshots.

Out of scope: problems that need a rooted or already compromised device, and issues in the Breez SDK, Spark or the token issuers themselves (report those to them).
