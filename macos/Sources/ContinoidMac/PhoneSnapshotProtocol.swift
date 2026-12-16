import Foundation

/*
 * Two small on-demand requests to the phone: what is on it now (`notifications_snapshot_draft1`) and its
 * own diagnostics report for Save logs together (`diagnostics_draft1`). Both are protocol 2, never agents.
 */

let notificationsSnapshotFeatureKey = "notifications_snapshot_draft1"
let diagnosticsFeatureKey = "diagnostics_draft1"

enum NotificationsSnapshotKinds {
    static let request = "notifications.snapshot_request"
    static let snapshot = "notifications.snapshot"
}

enum DiagnosticsKinds {
    static let request = "diagnostics.request"
    static let report = "diagnostics.report"
}

enum PhoneSnapshotLimits {
    static let requestBytes = 256
    static let snapshotBytes = 16_384
    static let reportBytes = 32_768
    static let maximumItems = 20
    static let maximumAppBytes = 128
    static let maximumTitleBytes = 128
    static let maximumTextBytes = 512
    static let maximumReportChars = 30_000
}

struct PhoneNotificationItem: Equatable {
    var app: String
    var title: String
    var text: String
    var postedAt: Date
    var packageName: String?
}

/// One `notifications.snapshot` payload.
struct PhoneNotificationsSnapshot: Equatable {
    var items: [PhoneNotificationItem]
    var truncated: Bool
    var requestID: UUID?
    var available: Bool

    enum ViewState: Equatable {
        case waiting, unavailable, timedOut
        case received(PhoneNotificationsSnapshot)
    }

    static func decode(_ plaintext: Data) -> PhoneNotificationsSnapshot? {
        guard plaintext.count <= PhoneSnapshotLimits.snapshotBytes,
              isStrictJSONObject(plaintext),
              hasNoDuplicateJSONKeys(plaintext),
              let object = (try? JSONSerialization.jsonObject(with: plaintext)) as? [String: Any],
              Set(object.keys).isSubset(of: ["version", "items", "truncated", "requestId", "available"]),
              jsonInteger(object["version"]) == 1,
              let truncated = jsonBool(object["truncated"]),
              let rawItems = object["items"] as? [[String: Any]],
              rawItems.count <= PhoneSnapshotLimits.maximumItems else { return nil }
        let requestID = (object["requestId"] as? String).flatMap(UUID.init(uuidString:))
        if object["requestId"] != nil && requestID == nil { return nil }
        let available = jsonBool(object["available"])
        if object["available"] != nil && available == nil { return nil }
        var items: [PhoneNotificationItem] = []
        for raw in rawItems {
            guard Set(raw.keys).isSubset(of: ["app", "title", "text", "postedAt", "packageName"]),
                  let app = raw["app"] as? String,
                  let title = raw["title"] as? String,
                  let text = raw["text"] as? String,
                  let postedAt = jsonInteger(raw["postedAt"]),
                  app.utf8.count <= PhoneSnapshotLimits.maximumAppBytes,
                  title.utf8.count <= PhoneSnapshotLimits.maximumTitleBytes,
                  text.utf8.count <= PhoneSnapshotLimits.maximumTextBytes else { continue }
            items.append(PhoneNotificationItem(
                app: app, title: title, text: text,
                postedAt: Date(timeIntervalSince1970: TimeInterval(postedAt) / 1000),
                packageName: (raw["packageName"] as? String).flatMap { name in
                    name.utf8.count <= 256 && !name.isEmpty ? name : nil
                }
            ))
        }
        return PhoneNotificationsSnapshot(items: items, truncated: truncated, requestID: requestID, available: available ?? true)
    }
}

/// One snapshot request at a time per phone, with a coalesced refresh behind it.
///
/// The glance asks the phone for a snapshot when it opens, on every poll, and again as soon as the phone
/// posts or removes a notification. The phone answers one request at a time, so a change that arrives
/// while a request is in flight is remembered here and fetched when the answer lands. Dropping it left
/// the list showing the notifications that were active before the new one arrived, until the next poll.
struct PhoneNotificationsRequestQueue {
    private(set) var target: String?
    private(set) var quiet = false
    private(set) var inFlight: (id: UUID, sessionID: String)?
    private(set) var refreshPending = false

    /// Starts a request, or returns nil when this phone is already answering one: the refresh is queued
    /// instead and is sent by `finish`. A request for another phone, or one the person asked for
    /// (not quiet), always starts because the caller cleared the previous one first.
    mutating func begin(deviceID: String, quietly: Bool, sessionID: String,
                        id: UUID = UUID()) -> (id: UUID, sessionID: String)? {
        if quietly, target == deviceID, inFlight != nil {
            refreshPending = true
            return nil
        }
        target = deviceID
        quiet = quietly
        inFlight = (id, sessionID)
        refreshPending = false
        return inFlight
    }

    /// The phone answered or the request timed out. True when a change arrived meanwhile, so the caller
    /// asks again at once; a late answer for an older request changes nothing.
    mutating func finish(_ requestID: UUID) -> Bool {
        guard inFlight?.id == requestID else { return false }
        inFlight = nil
        let queued = refreshPending
        refreshPending = false
        return queued
    }

    mutating func clear() {
        target = nil
        quiet = false
        inFlight = nil
        refreshPending = false
    }
}

/// One `diagnostics.report` payload.
struct PhoneDiagnosticsReport {
    var report: [String: Any]
    var requestID: UUID?

    static func decode(_ plaintext: Data) -> PhoneDiagnosticsReport? {
        guard plaintext.count <= PhoneSnapshotLimits.reportBytes,
              isStrictJSONObject(plaintext),
              hasNoDuplicateJSONKeys(plaintext),
              let object = (try? JSONSerialization.jsonObject(with: plaintext)) as? [String: Any],
              Set(object.keys).isSubset(of: ["version", "report", "requestId"]),
              jsonInteger(object["version"]) == 1,
              let report = object["report"] as? String,
              report.utf8.count <= PhoneSnapshotLimits.maximumReportChars,
              let reportObject = (try? JSONSerialization.jsonObject(with: Data(report.utf8))) as? [String: Any],
              reportObject["platform"] as? String == "android" else { return nil }
        let requestID = (object["requestId"] as? String).flatMap(UUID.init(uuidString:))
        if object["requestId"] != nil && requestID == nil { return nil }
        return PhoneDiagnosticsReport(report: reportObject, requestID: requestID)
    }
}
