import SwiftUI

/// The row's own title, which the search registry finds it by.
enum NotificationQuietText {
    static var row: String { L10n.text("quiet.title", fallback: "Mute device notifications") }
}

/*
 * Quiet hours for the phone's notifications (Nearside: "Mute them for 1 to 24 hours or until you
 * turn them back on. When it ends, what's still on the phone appears").
 *
 * Continoid forwards a phone's notifications to the Mac; this Mac can stop showing them for a
 * while without touching the phone or the app's per-app switches. Calls still ring (the call panel
 * and the ring setting are separate), so a silent phone never hides someone calling.
 *
 * The choice is this Mac's own, like Nearside's per-computer mute list, and is stored in
 * UserDefaults so it survives a relaunch. A time that ran out while Continoid was closed simply
 * reads as not quiet: nothing is replayed, because the phone's own notification shade still has
 * what arrived.
 */

enum NotificationQuietDuration: Int, CaseIterable, Identifiable {
    case off = 0
    case oneHour = 1
    case fourHours = 4
    case eightHours = 8
    case twelveHours = 12
    case twentyFourHours = 24
    /// Until the person turns them back on.
    case indefinite = -1

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .off: L10n.text("quiet.off", fallback: "Off")
        case .oneHour: L10n.text("quiet.1h", fallback: "1 hour")
        case .fourHours: L10n.text("quiet.4h", fallback: "4 hours")
        case .eightHours: L10n.text("quiet.8h", fallback: "8 hours")
        case .twelveHours: L10n.text("quiet.12h", fallback: "12 hours")
        case .twentyFourHours: L10n.text("quiet.24h", fallback: "24 hours")
        case .indefinite: L10n.text("quiet.indefinite", fallback: "Until I turn them on")
        }
    }

    var hours: Int? { self == .off || self == .indefinite ? nil : rawValue }
}

@MainActor
final class NotificationQuiet: ObservableObject {
    static let shared = NotificationQuiet()
    static let indefiniteKey = "settings.notifications.quietIndefinite"
    static let untilKey = "settings.notifications.quietUntil"
    private static let applicationsKey = "settings.notifications.mutedApplications"

    struct MutedApp: Codable, Identifiable {
        let id: String
        let name: String
        let until: Date?
    }

    @Published private(set) var applications: [MutedApp]

    private let defaults: UserDefaults
    private let clock: () -> Date

    init(defaults: UserDefaults = .standard, clock: @escaping () -> Date = Date.init) {
        self.defaults = defaults
        self.clock = clock
        let stored = defaults.data(forKey: Self.applicationsKey)
            .flatMap { try? JSONDecoder().decode([MutedApp].self, from: $0) } ?? []
        applications = stored
    }

    var mutedApplications: [MutedApp] {
        applications.filter { $0.until.map { $0 > clock() } ?? true }
    }

    func isAppMuted(_ package: String) -> Bool {
        mutedApplications.contains { $0.id == package }
    }

    func muteApp(_ package: String, name: String, for duration: NotificationQuietDuration) {
        var updated = mutedApplications.filter { $0.id != package }
        if duration != .off {
            let until = duration.hours.map { clock().addingTimeInterval(TimeInterval($0) * 3600) }
            updated.append(MutedApp(id: package, name: name, until: until))
        }
        applications = updated
        defaults.set(try? JSONEncoder().encode(updated), forKey: Self.applicationsKey)
    }

    /// Until they turn notifications back on.
    var isIndefinite: Bool {
        get { defaults.bool(forKey: Self.indefiniteKey) }
        set { defaults.set(newValue, forKey: Self.indefiniteKey) }
    }

    /// The end of a timed quiet period, if one was chosen.
    var until: Date? {
        get {
            guard defaults.object(forKey: Self.untilKey) != nil else { return nil }
            return Date(timeIntervalSince1970: defaults.double(forKey: Self.untilKey))
        }
        set {
            if let newValue {
                defaults.set(newValue.timeIntervalSince1970, forKey: Self.untilKey)
            } else {
                defaults.removeObject(forKey: Self.untilKey)
            }
        }
    }

    /// Whether phone notifications are hidden now. An expired time clears itself.
    func isQuiet() -> Bool {
        if isIndefinite { return true }
        guard let until else { return false }
        guard until > clock() else {
            self.until = nil
            return false
        }
        return true
    }

    func mute(_ duration: NotificationQuietDuration) {
        switch duration {
        case .off:
            unmute()
        case .indefinite:
            isIndefinite = true
            until = nil
        case .oneHour, .fourHours, .eightHours, .twelveHours, .twentyFourHours:
            isIndefinite = false
            until = clock().addingTimeInterval(TimeInterval(duration.rawValue) * 3600)
        }
    }

    func unmute() {
        isIndefinite = false
        until = nil
    }

    /// The picker's current choice, for Settings: a timed choice whose time passed reads as off.
    func duration() -> NotificationQuietDuration {
        if isIndefinite { return .indefinite }
        guard let until, until > clock() else { return .off }
        let remaining = until.timeIntervalSince(clock()) / 3600
        // The closest offered length whose time is still ahead; a hand-edited longer time reads as 24.
        return NotificationQuietDuration.allCases
            .filter { $0.hours != nil && Double($0.rawValue) >= remaining }
            .min { abs(Double($0.rawValue) - remaining) < abs(Double($1.rawValue) - remaining) } ?? .twentyFourHours
    }

    /// "Quiet until 14:30", "Quiet until you turn them on", or nil when not quiet.
    func summary(_ now: Date = Date()) -> String? {
        if isIndefinite { return L10n.text("quiet.summary.indefinite", fallback: "Device notifications are not shown on this Mac until you turn them back on.") }
        guard let until, until > now else { return nil }
        let formatter = DateFormatter()
        formatter.timeStyle = .short
        formatter.dateStyle = Calendar.current.isDateInToday(until) ? .none : .medium
        return String(format: L10n.text("quiet.summary.until", fallback: "Device notifications are not shown on this Mac until %@. Calls still ring."),
                      formatter.string(from: until))
    }
}

@MainActor
func notificationMuteMenu(package: String, applicationName: String, quiet: NotificationQuiet) -> some View {
    PopUpMenuButton(items: {
        if quiet.isAppMuted(package) {
            return [PopUpMenuItem(title: L10n.text("quiet.app.unmute", fallback: "Unmute on this Mac"), symbol: "bell") {
                quiet.muteApp(package, name: applicationName, for: .off)
            }]
        }
        return NotificationQuietDuration.allCases.filter { $0 != .off }.map { duration in
            PopUpMenuItem(title: duration.title, symbol: "clock") {
                quiet.muteApp(package, name: applicationName, for: duration)
            }
        }
    }) {
        Image(systemName: quiet.isAppMuted(package) ? "bell.slash.fill" : "bell.slash")
            .frame(width: 24, height: 24)
            .contentShape(Rectangle())
    }
    .fixedSize()
    .accessibilityLabel(L10n.text("quiet.app.action", fallback: "Mute this app on the Mac"))
}
