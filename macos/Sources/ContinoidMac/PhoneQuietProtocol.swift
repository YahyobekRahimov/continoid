import Foundation

/*
 * Remote phone quiet controls: Do Not Disturb & ringer silence (`phone_quiet_draft1`, docs/protocol.md).
 * Shared strict vectors: `protocol/test-vectors/phone-quiet-v1.json`.
 */

let phoneQuietFeatureKey = "phone_quiet_draft1"

enum PhoneQuietAvailability: Equatable {
    case waiting, unsupported, disabled, ready

    init(featureState: Data) {
        switch decodeOptionalFeatureFlag(featureState, phoneQuietFeatureKey) {
        case true?: self = .ready
        case false?: self = .disabled
        case nil: self = .unsupported
        }
    }

    func instructions(for phoneName: String) -> String? {
        switch self {
        case .waiting:
            return L10n.text("quick.quiet.waiting", fallback: "Waiting for the device’s quiet controls…")
        case .unsupported:
            return String(format: L10n.text("quick.quiet.update", fallback: "Update Continoid on %@ to use DND and Silence."), phoneName)
        case .disabled:
            return String(format: L10n.text("quick.quiet.enable", fallback: "On %@, search Continoid Settings for ‘Quiet device from Mac’ and enable it for this Mac."), phoneName)
        case .ready:
            return nil
        }
    }
}

enum PhoneQuietKinds {
    static let status = "phone.quiet_status"
    static let set = "phone.quiet_set"
    static let result = "phone.quiet_result"
}

enum PhoneQuietLimits {
    static let statusBytes = 1_024
    static let smallBytes = 512
    static let maxDurationSeconds = 86_400
    static let maxRemainingMs = 86_400_000
}

enum PhoneRingerMode: String, Equatable {
    case normal
    case vibrate
    case silent
}

enum PhoneSilenceMode: String, Equatable {
    case silent
    case vibrate
}

enum PhoneQuietTarget: String, Equatable {
    case dnd
    case silence
}

enum PhoneQuietAction: String, Equatable {
    case on
    case off
}

enum PhoneQuietStatusValue: String, Equatable {
    case done
    case refused
}

enum PhoneQuietRefuseReason: String, Equatable {
    case disabled
    case permissionRequired = "permission_required"
    case invalid
    case rateLimited = "rate_limited"
    case unavailable
    case failed
}

struct PhoneQuietStatusPacket: Equatable {
    let dndAccess: Bool
    let dndActive: Bool
    let dndOwned: Bool
    let dndRemainingMs: Int?
    let ringerMode: PhoneRingerMode
    let silenceOwned: Bool
    let silenceRemainingMs: Int?

    static func decode(_ data: Data) -> PhoneQuietStatusPacket? {
        guard let object = decodeStrictProtocolJSONObject(data, maxBytes: PhoneQuietLimits.statusBytes),
              jsonInteger(object["version"]) == 1,
              let dndAccess = jsonBool(object["dndAccess"]),
              let dndActive = jsonBool(object["dndActive"]),
              let dndOwned = jsonBool(object["dndOwned"]),
              let ringerRaw = object["ringerMode"] as? String,
              let ringerMode = PhoneRingerMode(rawValue: ringerRaw),
              let silenceOwned = jsonBool(object["silenceOwned"]),
              let rawDndMs = decodeRemainingMs(object["dndRemainingMs"]),
              let rawSilenceMs = decodeRemainingMs(object["silenceRemainingMs"]) else {
            return nil
        }
        return PhoneQuietStatusPacket(
            dndAccess: dndAccess,
            dndActive: dndActive,
            dndOwned: dndOwned,
            dndRemainingMs: dndOwned ? rawDndMs : nil,
            ringerMode: ringerMode,
            silenceOwned: silenceOwned,
            silenceRemainingMs: silenceOwned ? rawSilenceMs : nil
        )
    }

    private static func decodeRemainingMs(_ raw: Any?) -> Int?? {
        switch raw {
        case nil, is NSNull:
            return .some(nil)
        case let value:
            guard let ms = jsonInteger(value),
                  ms >= 0,
                  ms <= PhoneQuietLimits.maxRemainingMs else {
                return nil
            }
            return .some(ms)
        }
    }
}

struct PhoneQuietSetRequest: Equatable {
    let requestId: String
    let target: PhoneQuietTarget
    let action: PhoneQuietAction
    let mode: PhoneSilenceMode?
    let durationSeconds: Int?

    init?(
        requestId: String,
        target: PhoneQuietTarget,
        action: PhoneQuietAction,
        mode: PhoneSilenceMode? = nil,
        durationSeconds: Int? = nil
    ) {
        guard let canonicalID = isCanonicalProtocolUUID(requestId) else { return nil }
        if target == .silence && action == .on {
            self.mode = mode ?? .silent
        } else {
            guard mode == nil else { return nil }
            self.mode = nil
        }
        if let durationSeconds {
            guard action == .on,
                  durationSeconds >= 1,
                  durationSeconds <= PhoneQuietLimits.maxDurationSeconds else {
                return nil
            }
            self.durationSeconds = durationSeconds
        } else {
            self.durationSeconds = nil
        }
        self.requestId = canonicalID
        self.target = target
        self.action = action
    }

    static func decode(_ data: Data) -> PhoneQuietSetRequest? {
        guard let object = decodeStrictProtocolJSONObject(data, maxBytes: PhoneQuietLimits.smallBytes),
              jsonInteger(object["version"]) == 1,
              let requestId = isCanonicalProtocolUUID(object["requestId"]),
              let targetRaw = object["target"] as? String,
              let target = PhoneQuietTarget(rawValue: targetRaw),
              let actionRaw = object["action"] as? String,
              let action = PhoneQuietAction(rawValue: actionRaw),
              let decodedMode = decodeMode(object["mode"], target: target, action: action),
              let decodedDuration = decodeDuration(object["durationSeconds"], action: action) else {
            return nil
        }
        return PhoneQuietSetRequest(
            requestId: requestId,
            target: target,
            action: action,
            mode: decodedMode,
            durationSeconds: decodedDuration
        )
    }

    var payload: [String: Any] {
        var result: [String: Any] = [
            "version": 1,
            "requestId": requestId.lowercased(),
            "target": target.rawValue,
            "action": action.rawValue,
        ]
        if let mode, target == .silence && action == .on {
            result["mode"] = mode.rawValue
        }
        if let durationSeconds, action == .on {
            result["durationSeconds"] = durationSeconds
        }
        return result
    }

    func encoded() -> Data? {
        guard let data = try? JSONSerialization.data(withJSONObject: payload),
              data.count <= PhoneQuietLimits.smallBytes else {
            return nil
        }
        return data
    }

    private static func decodeMode(_ raw: Any?, target: PhoneQuietTarget, action: PhoneQuietAction) -> PhoneSilenceMode?? {
        let allowed = (target == .silence && action == .on)
        switch raw {
        case nil, is NSNull:
            return .some(allowed ? .silent : nil)
        case let string as String:
            guard allowed, let mode = PhoneSilenceMode(rawValue: string) else { return nil }
            return .some(mode)
        default:
            return nil
        }
    }

    private static func decodeDuration(_ raw: Any?, action: PhoneQuietAction) -> Int?? {
        switch raw {
        case nil, is NSNull:
            return .some(nil)
        case let value:
            guard action == .on,
                  let seconds = jsonInteger(value),
                  seconds >= 1,
                  seconds <= PhoneQuietLimits.maxDurationSeconds else {
                return nil
            }
            return .some(seconds)
        }
    }
}

struct PhoneQuietResultPacket: Equatable {
    let requestId: String
    let target: PhoneQuietTarget
    let status: PhoneQuietStatusValue
    let reason: PhoneQuietRefuseReason?

    static func decode(_ data: Data) -> PhoneQuietResultPacket? {
        guard let object = decodeStrictProtocolJSONObject(data, maxBytes: PhoneQuietLimits.smallBytes),
              jsonInteger(object["version"]) == 1,
              let requestId = isCanonicalProtocolUUID(object["requestId"]),
              let targetRaw = object["target"] as? String,
              let target = PhoneQuietTarget(rawValue: targetRaw),
              let statusRaw = object["status"] as? String,
              let status = PhoneQuietStatusValue(rawValue: statusRaw) else {
            return nil
        }
        let reason: PhoneQuietRefuseReason?
        switch status {
        case .done:
            reason = nil
        case .refused:
            if let raw = object["reason"] as? String {
                reason = PhoneQuietRefuseReason(rawValue: raw) ?? .failed
            } else {
                reason = .failed
            }
        }
        return PhoneQuietResultPacket(
            requestId: requestId,
            target: target,
            status: status,
            reason: reason
        )
    }
}

struct PhoneQuietState: Equatable {
    var dndAccess: Bool
    var dndActive: Bool
    var dndOwned: Bool
    var dndRemainingMs: Int?
    var dndExpiresAt: Date?
    var ringerMode: PhoneRingerMode
    var silenceOwned: Bool
    var silenceRemainingMs: Int?
    var silenceExpiresAt: Date?
    let receivedAt: Date
    let receivedUptime: TimeInterval

    init(
        status: PhoneQuietStatusPacket,
        receivedAt: Date = Date(),
        receivedUptime: TimeInterval = ProcessInfo.processInfo.systemUptime
    ) {
        self.dndAccess = status.dndAccess
        self.dndActive = status.dndActive
        self.dndOwned = status.dndOwned
        self.dndRemainingMs = (status.dndActive && status.dndOwned) ? status.dndRemainingMs : nil
        self.dndExpiresAt = self.dndRemainingMs.map { receivedAt.addingTimeInterval(Double($0) / 1000.0) }
        self.ringerMode = status.ringerMode
        self.silenceOwned = status.silenceOwned
        self.silenceRemainingMs = (status.ringerMode != .normal && status.silenceOwned) ? status.silenceRemainingMs : nil
        self.silenceExpiresAt = self.silenceRemainingMs.map { receivedAt.addingTimeInterval(Double($0) / 1000.0) }
        self.receivedAt = receivedAt
        self.receivedUptime = receivedUptime
    }

    var isSilenced: Bool {
        // Android can report a silent ringer while DND is active. Require a separate
        // Continoid silence request before treating that combination as another mode.
        ringerMode == .vibrate || (ringerMode == .silent && (!dndActive || silenceOwned))
    }

    var silenceOffTitle: String {
        silenceOwned
            ? L10n.text("quick.silence.restore", fallback: "Restore Ringer")
            : L10n.text("action.turnOff", fallback: "Turn Off")
    }
    var hasActiveTimer: Bool {
        (dndActive && dndRemainingMs != nil) || (isSilenced && silenceRemainingMs != nil)
    }

    /// Computes remaining seconds using the monotonic arrival clock when available so wall-clock jumps never skew timers.
    func remainingSeconds(for target: PhoneQuietTarget, now: Date, monotonicNow: TimeInterval? = nil) -> Int? {
        let remainingMs = target == .dnd ? dndRemainingMs : silenceRemainingMs
        guard let remainingMs else { return nil }
        let elapsed = max(0, monotonicNow.map { $0 - receivedUptime } ?? now.timeIntervalSince(receivedAt))
        return max(0, Int(ceil(Double(remainingMs) / 1000.0 - elapsed)))
    }
}

/// Formats remaining time cleanly for quiet-control timer cards (`M:SS` or `H:MM:SS`).
func formatPhoneQuietRemaining(seconds remaining: Int) -> String {
    let clamped = max(0, remaining)
    let hours = clamped / 3_600
    let minutes = (clamped % 3_600) / 60
    let seconds = clamped % 60
    if hours > 0 {
        return String(format: "%d:%02d:%02d", hours, minutes, seconds)
    }
    return String(format: "%d:%02d", minutes, seconds)
}

func formatPhoneQuietRemaining(until deadline: Date, now: Date) -> String {
    formatPhoneQuietRemaining(seconds: max(0, Int(ceil(deadline.timeIntervalSince(now)))))
}

/// Canonical English status line mapped by `StatusText` into EN/RU for a refused `phone.quiet_result`.
func phoneQuietRefusalStatus(target: PhoneQuietTarget, reason: PhoneQuietRefuseReason, peerName: String) -> String {
    switch reason {
    case .permissionRequired:
        return "Allow Do Not Disturb access on \(peerName)"
    case .disabled:
        return target == .dnd
            ? "Do Not Disturb control is turned off on \(peerName)"
            : "Ringer control is turned off on \(peerName)"
    case .invalid:
        return "That timer option is not supported on \(peerName)"
    case .rateLimited:
        return "Too many requests; try again in a moment"
    case .unavailable:
        return target == .dnd
            ? "Do Not Disturb is unavailable on \(peerName)"
            : "Ringer control is unavailable on \(peerName)"
    case .failed:
        return target == .dnd
            ? "Could not update Do Not Disturb on \(peerName)"
            : "Could not update ringer mode on \(peerName)"
    }
}
