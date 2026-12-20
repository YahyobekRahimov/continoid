# Continoid 1.0.4

Continoid connects an Android phone and a Mac locally first: sync your clipboard, handle notifications, calls, and texts, share screens, and transfer files over your local network, Tailscale, or an optional self-hosted encrypted relay.

## What's new in 1.0.4

- **Extend display:** Use an Android tablet as a second monitor for your Mac. Move apps and the Mac's keyboard and pointer between displays, with full-screen viewing, landscape and portrait support, and optional touch control when enabled. Stop or disconnect to remove the monitor automatically.
- **Phone quiet status:** See Do Not Disturb, Silent and Vibrate changes on the Mac, including changes made on Android. Focus sync also shares read-only Do Not Disturb status.
- **Clipboard:** Improved reliability of the Android clipboard change watcher.
- **macOS distribution:** Separate Apple silicon and Intel installers and update feeds, with architecture-aware Homebrew updates.

## Install

- **macOS (Homebrew):**
  ```sh
  brew tap continoid/tap && brew trust --cask continoid/tap/continoid && brew install --cask continoid/tap/continoid
  ```
- **macOS (DMG):** Download `Continoid-<version>-macOS.dmg` for Apple silicon or `Continoid-<version>-macOS-x86_64.dmg` for Intel, drag `Continoid.app` to Applications, and allow it once in **System Settings → Privacy & Security** if Gatekeeper prompts.
- **Android (APK):** Download `Continoid-<version>-Android.apk` and open it to install.
- **Browser extension:** Install `Continoid-<version>-Chrome.zip`, `-Edge.zip`, or `-Firefox.zip` following [docs/browser-extensions.md](https://github.com/continoid/continoid/blob/main/docs/browser-extensions.md).
- Checksums (`SHA256SUMS`) and release metadata are attached to the release.

## Notes and limitations

- The macOS app is ad-hoc signed without an Apple Developer ID certificate. Using Homebrew removes the download quarantine attribute automatically; manual DMG installs require allowing the app once in **System Settings → Privacy & Security**.
- Most permissions and features (SMS, Calls, remote control, screen sharing) remain off until explicitly enabled in setup or Settings.
- Update both Android and macOS together. If a pairing stops reconnecting across major changes, forget and pair again.
- Extended display uses macOS virtual-display technology and the existing Screen Recording permission. Tablet viewing requires no additional Android permissions. This feature was tested on macOS 15.8.4 with an Android 16 tablet emulator; physical tablet and other macOS configurations still need testing.
- The optional on-device code model is downloaded separately under the Gemma Terms of Use; the app works without it.

## Licence and source

Continoid is free software licensed under `AGPL-3.0-only`. See [LICENSE](https://github.com/continoid/continoid/blob/main/LICENSE), [NOTICE](https://github.com/continoid/continoid/blob/main/NOTICE), and [TRADEMARK.md](https://github.com/continoid/continoid/blob/main/TRADEMARK.md). Source and issues: <https://github.com/continoid/continoid>.
