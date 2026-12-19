import Foundation

/*
 * Authoritative active-call controls (`call_controls_draft1`, docs/protocol.md).
 * Shared strict vectors: `protocol/test-vectors/call-controls-v1.json`.
 */

let callControlsFeatureKey = "call_controls_draft1"

enum CallControlsKinds {
    static let controls = "calls.controls"
    static let control = "calls.control"
    static let controlResult = "calls.control_result"
}

enum CallControlsLimits {
    static let controlsBytes = 2_048
    static let smallBytes = 512
    static let visibleControls = 4
    static let maxControls = 6
    static let maxDialerControls = 12
    static let maxNotificationID = 512
    static let maxControlID = 64
    static let maxTitle = 64
}

enum CallActionRole: String, Equatable, Codable, CaseIterable {
    case answer
    case decline
    case hangUp = "hang_up"
    case mute
    case speaker
    case hold
    case other

    var isTerminal: Bool { self == .decline || self == .hangUp }
    var isPrimary: Bool { self == .answer || self == .decline || self == .hangUp }
}

private let answerCallActionTitles = ["answer", "accept", "ответить", "принять"]
private let declineCallActionTitles = ["decline", "reject", "отклонить"]
private let hangUpCallActionTitles = ["hang up", "hangup", "end call", "сбросить", "завершить"]
private let muteCallActionTitles = ["unmute", "mute", "микрофон", "без звука"]
private let speakerCallActionTitles = ["speaker", "loudspeaker", "speakerphone", "динамик", "громк"]
private let holdCallActionTitles = ["unhold", "hold", "resume", "удерж"]

/// Infers semantic role from legacy `notifications.post.actions` titles.
func callActionRole(_ title: String) -> CallActionRole {
    let normalized = title.lowercased()
    if declineCallActionTitles.contains(where: normalized.contains) { return .decline }
    if hangUpCallActionTitles.contains(where: normalized.contains) { return .hangUp }
    if answerCallActionTitles.contains(where: normalized.contains) { return .answer }
    if muteCallActionTitles.contains(where: normalized.contains) { return .mute }
    if speakerCallActionTitles.contains(where: normalized.contains) { return .speaker }
    if holdCallActionTitles.contains(where: normalized.contains) { return .hold }
    return .other
}

func callActionSymbol(role: CallActionRole, isActive: Bool? = nil) -> String {
    switch role {
    case .mute: isActive == true ? "mic.slash.fill" : "mic.fill"
    case .speaker: "speaker.wave.2.fill"
    case .hold: "pause.fill"
    case .answer: "phone.fill"
    case .decline, .hangUp: "phone.down.fill"
    case .other: "ellipsis.circle"
    }
}

func callActionSymbol(for action: RemoteCallAction) -> String {
    callActionSymbol(role: action.role, isActive: action.isActive)
}

func visibleCallActions(_ actions: [RemoteCallAction], limit: Int) -> [RemoteCallAction] {
    guard limit > 0 else { return [] }
    // Only the accessibility-backed speaker ID confirms that Android granted the service.
    var seen = Set<CallActionRole>()
    let available = actions.filter {
        ($0.role.isPrimary || $0.role == .mute ||
            ($0.role == .speaker && $0.isAuthoritative && $0.id == "dialer:speaker")) &&
            seen.insert($0.role.isTerminal ? .decline : $0.role).inserted
    }
    var visible = Array(available.prefix(limit))
    guard !visible.isEmpty,
          !visible.contains(where: { $0.role.isTerminal }),
          let end = available.dropFirst(limit).first(where: { $0.role.isTerminal }) else {
        return visible
    }
    visible[visible.count - 1] = end
    return visible
}

/// Splits up to `limit` call controls into compact rows without truncation:
/// 1-2 controls sit in one row; 3+ split secondary toggles above primary Answer/Decline/Hang Up.
func splitCallActionRows(_ actions: [RemoteCallAction], limit: Int) -> [[RemoteCallAction]] {
    let visible = visibleCallActions(actions, limit: limit)
    guard !visible.isEmpty else { return [] }
    if visible.count <= 2 { return [visible] }
    let secondary = visible.filter { !$0.role.isPrimary }
    let primary = visible.filter { $0.role.isPrimary }
    return [secondary, primary].filter { !$0.isEmpty }
}

/// Only answering, declining, or ending the call stops the local incoming ring; Mute, Speaker, and Hold keep the ring/card intact.
func callActionSilencesRinging(_ role: CallActionRole) -> Bool {
    role == .answer || role.isTerminal
}

/// Resolves active call actions: prefers valid `calls.controls` when permitted, else falls back to up to 4 legacy actions.
func resolveCallActions(
    snapshot: CallControlsSnapshot?,
    controlsPermitted: Bool,
    legacyActions: [(token: String, title: String, allowsReply: Bool)]
) -> [RemoteCallAction] {
    let actions: [RemoteCallAction]
    if let snapshot, controlsPermitted {
        actions = snapshot.controls.map {
            RemoteCallAction(
                id: $0.id,
                title: $0.title,
                role: $0.role,
                isActive: $0.active,
                isEnabled: $0.enabled,
                isAuthoritative: true
            )
        }
    } else {
        actions = legacyActions.filter { !$0.allowsReply }.map {
            RemoteCallAction(id: $0.token, title: $0.title)
        }
    }
    return visibleCallActions(actions, limit: CallControlsLimits.visibleControls)
}

/// Canonical English status line mapped by `StatusText` into EN/RU for a refused `calls.control_result`.
func callControlRefusalStatus(_ reason: CallControlRefuseReason, peerName: String, controlID: String? = nil) -> String {
    if reason == .permissionRequired && (controlID == "audio:speaker" || controlID == "dialer:speaker") {
        return "Enable Continoid dialer controls in Accessibility on \(peerName)"
    }
    if reason == .unavailable && (controlID == "audio:speaker" || controlID == "dialer:speaker") {
        return "Unlock \(peerName) and open the call screen to try Speaker again"
    }
    return switch reason {
    case .disabled: "Call controls are turned off on \(peerName)"
    case .notFound: "That call control is no longer available"
    case .unavailable: "That call control isn\u{2019}t available right now"
    case .permissionRequired: "Allow call controls on \(peerName)"
    case .failed: "Could not update call control"
    }
}

struct CallControlItem: Identifiable, Equatable {
    let id: String
    let role: CallActionRole
    let title: String
    let active: Bool?
    let enabled: Bool
}

struct CallControlsSnapshot: Equatable {
    let notificationId: String
    let callType: String
    let controls: [CallControlItem]

    static func decode(_ data: Data) -> CallControlsSnapshot? {
        guard let object = decodeStrictProtocolJSONObject(data, maxBytes: CallControlsLimits.controlsBytes),
              jsonInteger(object["version"]) == 1,
              let notificationId = nonBlankBoundedString(object["notificationId"], max: CallControlsLimits.maxNotificationID, allowControl: true),
              let callType = normalizedRemoteCallType(object["callType"] as? String),
              let rawControls = object["controls"] as? [Any] else {
            return nil
        }

        func decodeItem(_ entry: Any) -> CallControlItem? {
            guard let item = entry as? [String: Any],
                  let id = nonBlankBoundedString(item["id"], max: CallControlsLimits.maxControlID, allowControl: false),
                  let roleRaw = item["role"] as? String,
                  let title = nonBlankBoundedString(item["title"], max: CallControlsLimits.maxTitle, allowControl: false),
                  let active = optionalStrictBool(item["active"]),
                  let enabled = optionalStrictBool(item["enabled"]) else {
                return nil
            }
            return CallControlItem(
                id: id,
                role: CallActionRole(rawValue: roleRaw) ?? .other,
                title: title,
                active: active.value,
                enabled: enabled.value ?? true
            )
        }

        var seenIDs = Set<String>()
        let items = rawControls.compactMap(decodeItem).filter { seenIDs.insert($0.id).inserted }
        guard items.count <= CallControlsLimits.maxControls else { return nil }
        guard callType == "ongoing", let rawDialer = object["dialerControls"] as? [Any] else {
            return CallControlsSnapshot(notificationId: notificationId, callType: callType, controls: items)
        }
        let dialer = rawDialer.prefix(CallControlsLimits.maxDialerControls).compactMap(decodeItem)
            .filter { $0.id.hasPrefix("dialer:") && seenIDs.insert($0.id).inserted }
        let replacesSpeaker = dialer.contains { $0.role == .speaker }
        let replacesHold = dialer.contains { $0.role == .hold }
        let replacesKeypad = dialer.contains { $0.id == "dialer:keypad" }
        let dialerTitles = Set(dialer.map { $0.title.lowercased() })
        let retained = items.filter { item in
            if item.role.isPrimary { return true }
            if replacesSpeaker && item.role == .speaker { return false }
            if replacesHold && item.role == .hold { return false }
            if replacesKeypad && item.id == "system:keypad" { return false }
            return !dialerTitles.contains(item.title.lowercased())
        }
        return CallControlsSnapshot(notificationId: notificationId, callType: callType, controls: retained + dialer)
    }
}

struct CallControlRequest: Equatable {
    let requestId: String
    let notificationId: String
    let controlId: String
    let desiredActive: Bool?

    static func decode(_ data: Data) -> CallControlRequest? {
        guard let object = decodeStrictProtocolJSONObject(data, maxBytes: CallControlsLimits.smallBytes),
              jsonInteger(object["version"]) == 1,
              let requestId = isCanonicalProtocolUUID(object["requestId"]),
              let notificationId = nonBlankBoundedString(object["notificationId"], max: CallControlsLimits.maxNotificationID, allowControl: true),
              let controlId = nonBlankBoundedString(object["controlId"], max: CallControlsLimits.maxControlID, allowControl: false),
              let desiredActive = optionalStrictBool(object["desiredActive"]) else {
            return nil
        }
        return CallControlRequest(
            requestId: requestId,
            notificationId: notificationId,
            controlId: controlId,
            desiredActive: desiredActive.value
        )
    }

    var payload: [String: Any] {
        var result: [String: Any] = [
            "version": 1,
            "requestId": requestId.lowercased(),
            "notificationId": notificationId,
            "controlId": controlId,
        ]
        if let desiredActive {
            result["desiredActive"] = desiredActive
        }
        return result
    }

    func encoded() -> Data? {
        guard isCanonicalProtocolUUID(requestId) != nil,
              nonBlankBoundedString(notificationId, max: CallControlsLimits.maxNotificationID, allowControl: true) != nil,
              nonBlankBoundedString(controlId, max: CallControlsLimits.maxControlID, allowControl: false) != nil,
              let data = try? JSONSerialization.data(withJSONObject: payload),
              data.count <= CallControlsLimits.smallBytes else {
            return nil
        }
        return data
    }
}

enum CallControlStatus: String, Equatable {
    case done
    case refused
}

enum CallControlRefuseReason: String, Equatable {
    case disabled
    case notFound = "not_found"
    case unavailable
    case permissionRequired = "permission_required"
    case failed
}

struct CallControlResult: Equatable {
    let requestId: String
    let notificationId: String
    let controlId: String
    let status: CallControlStatus
    let reason: CallControlRefuseReason?
    let active: Bool?

    static func decode(_ data: Data) -> CallControlResult? {
        guard let object = decodeStrictProtocolJSONObject(data, maxBytes: CallControlsLimits.smallBytes),
              jsonInteger(object["version"]) == 1,
              let requestId = isCanonicalProtocolUUID(object["requestId"]),
              let notificationId = nonBlankBoundedString(object["notificationId"], max: CallControlsLimits.maxNotificationID, allowControl: true),
              let controlId = nonBlankBoundedString(object["controlId"], max: CallControlsLimits.maxControlID, allowControl: false),
              let statusRaw = object["status"] as? String,
              let status = CallControlStatus(rawValue: statusRaw),
              let active = optionalStrictBool(object["active"]) else {
            return nil
        }
        let reason: CallControlRefuseReason?
        switch status {
        case .done:
            reason = nil
        case .refused:
            if let raw = object["reason"] as? String {
                reason = CallControlRefuseReason(rawValue: raw) ?? .failed
            } else {
                reason = .failed
            }
        }
        return CallControlResult(
            requestId: requestId,
            notificationId: notificationId,
            controlId: controlId,
            status: status,
            reason: reason,
            active: active.value
        )
    }
}

private struct OptionalBoolField {
    let value: Bool?
}

private func optionalStrictBool(_ raw: Any?) -> OptionalBoolField? {
    switch raw {
    case nil, is NSNull:
        return OptionalBoolField(value: nil)
    case let value:
        guard let flag = jsonBool(value) else { return nil }
        return OptionalBoolField(value: flag)
    }
}

private func nonBlankBoundedString(_ raw: Any?, max: Int, allowControl: Bool) -> String? {
    guard let text = raw as? String,
          !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
          text.count <= max,
          allowControl || !containsProtocolControlCharacters(text) else {
        return nil
    }
    return text
}
