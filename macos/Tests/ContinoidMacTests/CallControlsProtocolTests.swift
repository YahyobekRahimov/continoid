import Foundation
import XCTest
@testable import ContinoidMac

final class CallControlsProtocolTests: XCTestCase {
    func testSpeakerRefusalsExplainHowToRestoreDialerControl() {
        XCTAssertEqual(callControlRefusalStatus(.permissionRequired, peerName: "Pixel", controlID: "audio:speaker"),
                       "Enable Continoid dialer controls in Accessibility on Pixel")
        XCTAssertEqual(callControlRefusalStatus(.unavailable, peerName: "Pixel", controlID: "dialer:speaker"),
                       "Unlock Pixel and open the call screen to try Speaker again")
        XCTAssertEqual(callControlRefusalStatus(.permissionRequired, peerName: "Pixel", controlID: "sys:answer"),
                       "Allow call controls on Pixel")
    }

    func testDialerControlsReplaceTheSoftwareSpeakerAndKeepOtherCallActions() throws {
        let data = Data(#"""
        {"version":1,"notificationId":"call","callType":"ongoing","controls":[
          {"id":"audio:mute","role":"mute","title":"Mute"},
          {"id":"audio:speaker","role":"speaker","title":"Speaker"},
          {"id":"system:keypad","role":"other","title":"Keypad on phone"},
          {"id":"sys:hang_up","role":"hang_up","title":"Hang up"}
        ],"dialerControls":[
          {"id":"dialer:speaker","role":"speaker","title":"Speaker","active":true},
          {"id":"dialer:keypad","role":"other","title":"Keypad on phone"},
          {"id":"dialer:record","role":"other","title":"Record call"},
          {"id":"unexpected","role":"other","title":"Invalid extension"}
        ]}
        """#.utf8)
        let snapshot = try XCTUnwrap(CallControlsSnapshot.decode(data))
        XCTAssertEqual(snapshot.controls.map(\.id), ["audio:mute", "sys:hang_up", "dialer:speaker", "dialer:keypad", "dialer:record"])
        XCTAssertEqual(snapshot.controls.first { $0.role == .speaker }?.active, true)
    }

    private var vectors: [String: Any] = [:]

    override func setUpWithError() throws {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .appendingPathComponent("../../../protocol/test-vectors/call-controls-v1.json")
        vectors = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }

    func testControlsVectors() throws {
        try each("controls") { vector in
            let result: Any = CallControlsSnapshot.decode(plaintext(vector)).map { snapshot in
                [
                    "notificationId": snapshot.notificationId,
                    "callType": snapshot.callType,
                    "controls": snapshot.controls.map { item in
                        [
                            "id": item.id,
                            "role": item.role.rawValue,
                            "title": item.title,
                            "active": item.active ?? NSNull(),
                            "enabled": item.enabled,
                        ] as [String: Any]
                    },
                ] as [String: Any]
            } ?? "reject"
            return Self.same(result, vector["expect"])
        }
    }

    func testControlRequestVectors() throws {
        try each("control") { vector in
            let decoded = CallControlRequest.decode(plaintext(vector))
            let result: Any = decoded.map { req in
                [
                    "requestId": req.requestId,
                    "notificationId": req.notificationId,
                    "controlId": req.controlId,
                    "desiredActive": req.desiredActive ?? NSNull(),
                ] as [String: Any]
            } ?? "reject"
            guard Self.same(result, vector["expect"]) else { return false }
            if let req = decoded {
                guard let encoded = req.encoded(),
                      let roundTrip = CallControlRequest.decode(encoded) else { return false }
                XCTAssertEqual(roundTrip, req)
            }
            return true
        }
    }

    func testControlResultVectors() throws {
        try each("controlResult") { vector in
            let result: Any = CallControlResult.decode(plaintext(vector)).map { res in
                [
                    "requestId": res.requestId,
                    "notificationId": res.notificationId,
                    "controlId": res.controlId,
                    "status": res.status.rawValue,
                    "reason": res.reason?.rawValue ?? NSNull(),
                    "active": res.active ?? NSNull(),
                ] as [String: Any]
            } ?? "reject"
            return Self.same(result, vector["expect"])
        }
    }

    private func each(_ group: String, file: StaticString = #filePath, line: UInt = #line, _ check: ([String: Any]) throws -> Bool) throws {
        let list = try XCTUnwrap(vectors[group] as? [[String: Any]])
        XCTAssertGreaterThan(list.count, 5)
        let failed = list.filter { ((try? check($0)) ?? false) == false }.map { $0["name"] as? String ?? "unknown" }
        XCTAssertEqual(failed, [], "\(group) vectors mismatched", file: file, line: line)
    }

    func testCallActionSilencesRingingOnlyForAnswerAndEndActions() {
        XCTAssertTrue(callActionSilencesRinging(.answer))
        XCTAssertTrue(callActionSilencesRinging(.decline))
        XCTAssertTrue(callActionSilencesRinging(.hangUp))
        XCTAssertFalse(callActionSilencesRinging(.mute))
        XCTAssertFalse(callActionSilencesRinging(.speaker))
        XCTAssertFalse(callActionSilencesRinging(.hold))
        XCTAssertFalse(callActionSilencesRinging(.other))
    }

    func testResolveCallActionsKeepsOnlyBasicControlsAndRequiresAccessibilitySpeaker() {
        let snapshot = CallControlsSnapshot(
            notificationId: "call-1",
            callType: "ongoing",
            controls: [
                CallControlItem(id: "sys:mute", role: .mute, title: "Mute", active: true, enabled: true),
                CallControlItem(id: "audio:speaker", role: .speaker, title: "Speaker", active: false, enabled: true),
                CallControlItem(id: "dialer:speaker", role: .speaker, title: "Speaker", active: false, enabled: true),
                CallControlItem(id: "sys:hold", role: .hold, title: "Hold", active: false, enabled: false),
                CallControlItem(id: "sys:hang", role: .hangUp, title: "Hang Up", active: nil, enabled: true),
            ]
        )
        let legacy = [
            ("t1", "Reply", true),
            ("t2", "Mute", false),
            ("t3", "Speaker", false),
            ("t4", "Hold", false),
            ("t5", "Bluetooth", false),
            ("t6", "Hang Up", false),
        ]
        let preferred = resolveCallActions(snapshot: snapshot, controlsPermitted: true, legacyActions: legacy)
        XCTAssertEqual(preferred.map(\.id), ["sys:mute", "dialer:speaker", "sys:hang"])
        XCTAssertTrue(preferred.allSatisfy(\.isAuthoritative))
        XCTAssertEqual(preferred[0].isActive, true)
        XCTAssertEqual(preferred[1].isActive, false)
        let withoutPermission = CallControlsSnapshot(notificationId: snapshot.notificationId, callType: snapshot.callType,
                                                     controls: snapshot.controls.filter { $0.id != "dialer:speaker" })
        XCTAssertEqual(resolveCallActions(snapshot: withoutPermission, controlsPermitted: true, legacyActions: []).map(\.id),
                       ["sys:mute", "sys:hang"])

        let fallback = resolveCallActions(snapshot: snapshot, controlsPermitted: false, legacyActions: legacy)
        XCTAssertEqual(fallback.map(\.id), ["t2", "t6"])
        XCTAssertTrue(fallback.allSatisfy { !$0.isAuthoritative })
    }

    func testCallControlRefusalStatusesLocalizeInEnglishAndRussian() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        L10n.bundle = try XCTUnwrap(Bundle(path: root.appendingPathComponent("Resources/ru.lproj").path))
        L10n.language = "ru"
        defer {
            L10n.bundle = .main
            L10n.language = nil
        }
        for reason in [CallControlRefuseReason.disabled, .notFound, .unavailable, .permissionRequired, .failed] {
            let english = callControlRefusalStatus(reason, peerName: "OnePlus 11")
            let russian = StatusText.localized(english)
            XCTAssertNotEqual(russian, english, "Missing Russian StatusText translation for \(reason.rawValue)")
        }
    }

    private func plaintext(_ vector: [String: Any]) -> Data {
        if let raw = vector["plaintextString"] as? String { return Data(raw.utf8) }
        return (try? JSONSerialization.data(withJSONObject: vector["plaintext"] as Any, options: [.fragmentsAllowed])) ?? Data()
    }

    private static func same(_ result: Any, _ expected: Any?) -> Bool {
        guard let expected else { return false }
        return NSArray(object: result).isEqual(to: [expected])
    }
}
