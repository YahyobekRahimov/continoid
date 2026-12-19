# Continoid 1.0.2

Continoid connects an Android phone and a Mac locally first: sync your clipboard, handle notifications, calls, and texts, share screens, and transfer files over your local network, Tailscale, or an optional self-hosted encrypted relay.

## What's new in 1.0.2

- Incoming calls can alert the most recently used unlocked Mac or the sole available Mac when no active or preferred Mac is available.
- The call card has simpler controls, and the Calls window can refresh recent calls and show repeat calls to the same number separately.
- The Android connection notification can be dismissed on supported devices. General settings links to its notification settings, and the Devices tab has a power button to turn off Continoid.
- Automatic updates check every 30 minutes on all channels when automatic updates for all devices are enabled, with more reliable handling of failed checks.
- Android can recover its existing device ID when the main preference is missing, helping preserve pairings.
- macOS notification banners show automatically copied verification codes more clearly.

## Install

- **macOS (Homebrew):**
  ```sh
  brew tap continoid/tap && brew trust --cask continoid/tap/continoid && brew install --cask continoid/tap/continoid
  ```
- **macOS (DMG):** Download `Continoid-<version>-macOS.dmg`, drag `Continoid.app` to Applications, and allow it once in **System Settings → Privacy & Security** if Gatekeeper prompts.
- **Android (APK):** Download `Continoid-<version>-Android.apk` and open it to install.
- **Browser extension:** Install `Continoid-<version>-Chrome.zip`, `-Edge.zip`, or `-Firefox.zip` following [docs/browser-extensions.md](https://github.com/continoid/continoid/blob/main/docs/browser-extensions.md).
- Checksums (`SHA256SUMS`) and release metadata are attached to the release.

## Notes and limitations

- The macOS app is ad-hoc signed without an Apple Developer ID certificate. Using Homebrew removes the download quarantine attribute automatically; manual DMG installs require allowing the app once in **System Settings → Privacy & Security**.
- Most permissions and features (SMS, Calls, remote control, screen sharing) remain off until explicitly enabled in setup or Settings.
- Update both Android and macOS together. If a pairing stops reconnecting across major changes, forget and pair again.
- The optional on-device code model is downloaded separately under the Gemma Terms of Use; the app works without it.

## Licence and source

Continoid is free software licensed under `AGPL-3.0-only`. See [LICENSE](https://github.com/continoid/continoid/blob/main/LICENSE), [NOTICE](https://github.com/continoid/continoid/blob/main/NOTICE), and [TRADEMARK.md](https://github.com/continoid/continoid/blob/main/TRADEMARK.md). Source and issues: <https://github.com/continoid/continoid>.
