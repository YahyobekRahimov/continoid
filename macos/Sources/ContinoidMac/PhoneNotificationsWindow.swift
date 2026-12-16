import AppKit
import SwiftUI

/// What is on the phone now (`notifications_snapshot_draft1`): the person asks, the phone answers its active
/// notifications, and the list is shown and forgotten. Nothing is written to disk.
@MainActor
final class PhoneNotificationsWindowController: NSObject, NSWindowDelegate {
    private static let shared = PhoneNotificationsWindowController()
    private var controller: NSWindowController?
    private weak var pairing: PairingCoordinator?

    static func show(pairing: PairingCoordinator, deviceID: String?, name: String?) {
        guard let deviceID, pairing.phoneNotificationsAvailable(for: deviceID) else { return }
        RevealAuth.shared.require(
            L10n.text("phoneNotifications.unlock", fallback: "Show your phone’s notifications")
        ) { [weak pairing] in
            guard let pairing, pairing.phoneNotificationsAvailable(for: deviceID) else { return }
            shared.showWindow(pairing: pairing, deviceID: deviceID, name: name)
        }
    }

    private func showWindow(pairing: PairingCoordinator, deviceID: String, name: String?) {
        self.pairing = pairing
        let view = PhoneNotificationsWindowView(pairing: pairing, deviceID: deviceID, name: name)
        let hosting = NSHostingController(rootView: BrandRoot(reduceMotion: false) { view })
        if let window = controller?.window {
            window.contentViewController = hosting
        } else {
            let window = NSWindow(contentViewController: hosting)
            window.title = L10n.text("phoneNotifications.title", fallback: "On the phone now")
            window.styleMask = [.titled, .closable, .resizable]
            window.setContentSize(NSSize(width: 420, height: 480))
            window.isReleasedWhenClosed = false
            window.delegate = self
            controller = NSWindowController(window: window)
        }
        pairing.requestPhoneNotifications(deviceID: deviceID)
        controller?.showWindow(nil)
        if let window = controller?.window { ContinoidWindows.activateAndShow(window) }
    }

    func windowWillClose(_ notification: Notification) {
        pairing?.clearPhoneNotifications()
        controller = nil
    }
}

private struct PhoneNotificationsWindowView: View {
    @ObservedObject var pairing: PairingCoordinator
    let deviceID: String
    let name: String?
    @ObservedObject private var quiet = NotificationQuiet.shared
    @Environment(\.brand) private var c

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Text(name.map {
                    String(format: L10n.text("phoneNotifications.from", fallback: "On %@"), $0)
                } ?? L10n.text("phoneNotifications.title", fallback: "On the phone now"))
                    .font(BrandFont.heading(15))
                    .foregroundStyle(c.on)
                    .lineLimit(1)
                Spacer()
                if pairing.screenAvailable(for: deviceID) {
                    Button(L10n.text("phoneNotifications.screen", fallback: "Show screen…")) {
                        _ = pairing.showPhoneScreen(with: deviceID)
                    }
                    .buttonStyle(PillButtonStyle(kind: .outline, height: 28))
                }
                Button(L10n.text("phoneNotifications.refresh", fallback: "Refresh")) {
                    RevealAuth.shared.require(
                        L10n.text("phoneNotifications.unlock", fallback: "Show your phone’s notifications")
                    ) { pairing.requestPhoneNotifications(deviceID: deviceID) }
                }
                .buttonStyle(PillButtonStyle(kind: .tonal, height: 28))
                .disabled(!pairing.phoneNotificationsAvailable(for: deviceID) || pairing.phoneNotificationsState == .waiting)
            }
            .padding(.horizontal, 16)
            .frame(height: 52)
            Divider().opacity(0.4)
            switch pairing.phoneNotificationsState {
            case let .received(snapshot):
                if snapshot.items.isEmpty {
                    empty(L10n.text("phoneNotifications.empty", fallback: "Nothing is showing on the phone."))
                } else {
                    ScrollView {
                        LazyVStack(spacing: 0) {
                            ForEach(Array(snapshot.items.enumerated()), id: \.offset) { _, item in
                                row(item)
                                Divider().opacity(0.3)
                            }
                            if snapshot.truncated {
                                Text(L10n.text("phoneNotifications.truncated", fallback: "More notifications are on the phone; only the newest are shown."))
                                    .font(BrandFont.body(11))
                                    .foregroundStyle(c.on2)
                                    .padding(12)
                            }
                        }
                    }
                }
            case .waiting:
                ProgressView(L10n.text("phoneNotifications.waiting", fallback: "Asking the phone for its notifications…"))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            case .unavailable:
                empty(L10n.text("phoneNotifications.unavailable", fallback: "Connect the phone and allow notification access."))
            case .timedOut:
                empty(L10n.text("phoneNotifications.timeout", fallback: "The phone didn’t respond. Try Refresh."))
            }
        }
        .background { MacFloatingGlassBackdrop(cornerRadius: 0) }
    }

    private func row(_ item: PhoneNotificationItem) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                Text(item.app)
                    .font(BrandFont.body(11, .semibold))
                    .foregroundStyle(c.on2)
                    .lineLimit(1)
                Spacer()
                if let package = item.packageName {
                    notificationMuteMenu(package: package, applicationName: item.app, quiet: quiet)
                }
                Text(item.postedAt, style: .time)
                    .font(BrandFont.body(11))
                    .foregroundStyle(c.on2)
                    .monospacedDigit()
            }
            if !item.title.isEmpty {
                Text(item.title)
                    .font(BrandFont.body(13, .semibold))
                    .foregroundStyle(c.on)
                    .lineLimit(1)
            }
            if !item.text.isEmpty {
                Text(item.text)
                    .font(BrandFont.body(12))
                    .foregroundStyle(c.on2)
                    .lineLimit(3)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func empty(_ text: String) -> some View {
        VStack(spacing: 8) {
            Image(systemName: "bell")
                .font(.system(size: 26, weight: .light))
                .foregroundStyle(c.on2)
            Text(text)
                .font(BrandFont.body(12))
                .foregroundStyle(c.on2)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(24)
    }
}
