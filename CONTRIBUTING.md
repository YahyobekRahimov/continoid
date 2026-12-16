# Contributing to Continoid

Thanks for helping. This page is the short version: what to send, how to run the checks, and the
terms your contribution comes under.

By contributing you agree that your contribution is licensed under the GNU Affero General Public
License, version 3 (`AGPL-3.0-only`), and that you have the right to license it on those terms. That
is the whole agreement; there is no copyright assignment and no CLA.

## Before you write code

- **Open an issue first** for anything bigger than a bug fix or a small cleanup: a new feature, a
  new message kind, a change to the wire protocol, a new dependency. It is easier to agree on the
  shape than to rework a pull request.
- **Plugin proposals** should define capabilities, message schemas, permissions, privacy impact and
  failure behaviour before any code.
- **Search the issues** for the same problem, and say what you already tried.
- **Do not send secrets or personal data.** No real clipboard contents, message text, phone numbers,
  keystores, signing keys, `.env` files or logs from someone else's device. Test fixtures use fake
  values (`/Users/test`, `+91 98765 43210`).

## Sending a change

1. Fork, branch from `main`, keep the change narrowly scoped and independently testable.
2. Write the tests with the change. Both apps have test suites and CI runs them.
3. Sign off every commit, which certifies the Developer Certificate of Origin 1.1
   (<https://developercertificate.org/>):

   ```bash
   git commit -s -m "Fix the clipboard race on wake"
   ```

   The sign-off is a `Signed-off-by: Your Name <you@example.com>` line. Use your real name and an
   address you can be reached at. `git rebase --signoff main` adds it to a branch you already wrote.
4. Open a pull request and fill in the template. Link the issue it closes.
5. Keep the pull request to one subject. Separate refactors from behaviour changes.

## Running the checks

These are close to what CI runs. Run them before you open the pull request.

```bash
# Android: lint, unit tests and a debug build
cd android && ./gradlew :app:lintDebug :core:discovery:lintDebug \
  :app:testDebugUnitTest :core:discovery:testDebugUnitTest :app:assembleDebug

# macOS: tests (warnings are errors) and the app bundle
cd macos && swift test -Xswiftc -warnings-as-errors --skip MacTrustRegistryTests && ./build-app.sh

# Release scripts
python3 -m unittest discover -s scripts/continoid/tests
```

Android needs JDK 17 and Android SDK 36. The Mac needs Swift 5.10 or later (the package is Swift 6
strict-concurrency clean, and CI treats warnings as errors). The Rust workspace builds with the
toolchain in `scripts/continoid/rust-toolchain.sh`.

## Rules the code follows

- **Protocol first.** Document a protocol change in [docs/protocol.md](docs/protocol.md) before you
  implement it; the compatibility rules are in
  [docs/protocol-contract.md](docs/protocol-contract.md). Every message kind goes in
  `protocol/messages.json`, and a test on each platform fails if code uses a kind that is missing.
- **Frozen vectors.** `protocol/test-vectors/` holds golden vectors both platforms must match.
  Change one only with a protocol change, and update both platforms in the same pull request.
- **Copy.** English is British ("licence", "colour", "cancel" not "canceled"), and no table or string
  uses an em dash. Russian strings are translated, not left in English, except where a product name
  or a support report is deliberately English.
- **Accessibility.** New controls need a label, a keyboard path on the Mac, and a sensible focus
  order. Screens are checked at 200% text size.
- **Security.** The threat model is in [SECURITY.md](SECURITY.md). New network input is untrusted;
  new permissions need a reason and a place in the setup flow.

## Review

A maintainer reviews every pull request. Expect questions about the threat model, the failure path
and the tests rather than about style. Changes that touch pairing, crypto, permissions or the
protocol need a second reviewer.

## Code of conduct

Participation is covered by [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
