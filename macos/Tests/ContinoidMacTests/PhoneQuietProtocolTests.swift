import Foundation
import XCTest
@testable import ContinoidMac

final class PhoneQuietProtocolTests: XCTestCase {
    func testFeatureAdvertisementDistinguishesOffFromUnsupported() {
        let missing = Data(#"{"version":1,"features":{}}"#.utf8)
        let off = Data(#"{"version":1,"features":{"phone_quiet_draft1":false}}"#.utf8)
        let on = Data(#"{"version":1,"features":{"phone_quiet_draft1":true}}"#.utf8)
        let malformed = Data(#"{"version":1,"features":{"phone_quiet_draft1":1}}"#.utf8)

        XCTAssertEqual(PhoneQuietAvailability(featureState: missing), .unsupported)
        XCTAssertEqual(PhoneQuietAvailability(featureState: malformed), .unsupported)
        let disabled = PhoneQuietAvailability(featureState: off)
        XCTAssertEqual(disabled, .disabled)
        XCTAssertTrue(disabled.instructions(for: "Test Phone")?.contains("Quiet device from Mac") == true)
        let ready = PhoneQuietAvailability(featureState: on)
        XCTAssertEqual(ready, .ready)
        XCTAssertNil(ready.instructions(for: "Test Phone"))
    }

    private var vectors: [String: Any] = [:]

    override func setUpWithError() throws {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .appendingPathComponent("../../../protocol/test-vectors/phone-quiet-v1.json")
        vectors = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }

    func testStatusVectors() throws {
        try each("status") { vector in
            let result: Any = PhoneQuietStatusPacket.decode(plaintext(vector)).map { status in
                [
                    "dndAccess": status.dndAccess,
                    "dndActive": status.dndActive,
                    "dndOwned": status.dndOwned,
                    "dndRemainingMs": status.dndRemainingMs ?? NSNull(),
                    "ringerMode": status.ringerMode.rawValue,
                    "silenceOwned": status.silenceOwned,
                    "silenceRemainingMs": status.silenceRemainingMs ?? NSNull(),
                ] as [String: Any]
            } ?? "reject"
            return Self.same(result, vector["expect"])
        }
    }

    func testSetRequestVectors() throws {
        try each("set") { vector in
            let decoded = PhoneQuietSetRequest.decode(plaintext(vector))
            let result: Any = decoded.map { req in
                [
                    "requestId": req.requestId,
                    "target": req.target.rawValue,
                    "action": req.action.rawValue,
                    "mode": req.mode?.rawValue ?? NSNull(),
                    "durationSeconds": req.durationSeconds ?? NSNull(),
                ] as [String: Any]
            } ?? "reject"
            guard Self.same(result, vector["expect"]) else { return false }
            if let req = decoded {
                guard let encoded = req.encoded(),
                      let roundTrip = PhoneQuietSetRequest.decode(encoded) else { return false }
                XCTAssertEqual(roundTrip, req)
            }
            return true
        }
    }

    func testResultVectors() throws {
        try each("result") { vector in
            let result: Any = PhoneQuietResultPacket.decode(plaintext(vector)).map { packet in
                [
                    "requestId": packet.requestId,
                    "target": packet.target.rawValue,
                    "status": packet.status.rawValue,
                    "reason": packet.reason?.rawValue ?? NSNull(),
                ] as [String: Any]
            } ?? "reject"
            return Self.same(result, vector["expect"])
        }
    }

    func testPhoneQuietStateAnchorsTimersToArrivalClock() {
        let base = Date(timeIntervalSince1970: 1_700_000_000)
        let packet = PhoneQuietStatusPacket(
            dndAccess: true,
            dndActive: true,
            dndOwned: true,
            dndRemainingMs: 1_800_000,
            ringerMode: .vibrate,
            silenceOwned: true,
            silenceRemainingMs: 90_000
        )
        let state = PhoneQuietState(status: packet, receivedAt: base, receivedUptime: 100.0)
        XCTAssertEqual(state.dndExpiresAt, base.addingTimeInterval(1_800))
        XCTAssertEqual(state.silenceExpiresAt, base.addingTimeInterval(90))
        XCTAssertTrue(state.hasActiveTimer)
        // Monotonic elapsed time wins even if wall clock shifts far ahead or backward.
        let jumpedWallClock = base.addingTimeInterval(10_000)
        XCTAssertEqual(state.remainingSeconds(for: .dnd, now: jumpedWallClock, monotonicNow: 112.0), 1_788)
        XCTAssertEqual(state.remainingSeconds(for: .silence, now: jumpedWallClock, monotonicNow: 115.0), 75)
        XCTAssertEqual(formatPhoneQuietRemaining(until: base.addingTimeInterval(872), now: base), "14:32")
        XCTAssertEqual(formatPhoneQuietRemaining(until: base.addingTimeInterval(3_665), now: base), "1:01:05")
    }

    func testPhoneQuietRefusalStatusesLocalizeInEnglishAndRussian() throws {
        XCTAssertEqual(
            phoneQuietRefusalStatus(target: .dnd, reason: .permissionRequired, peerName: "OnePlus 11"),
            "Allow Do Not Disturb access on OnePlus 11"
        )
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        L10n.bundle = try XCTUnwrap(Bundle(path: root.appendingPathComponent("Resources/ru.lproj").path))
        L10n.language = "ru"
        defer {
            L10n.bundle = .main
            L10n.language = nil
        }
        for target in [PhoneQuietTarget.dnd, .silence] {
            for reason in [PhoneQuietRefuseReason.disabled, .permissionRequired, .invalid, .rateLimited, .unavailable, .failed] {
                let english = phoneQuietRefusalStatus(target: target, reason: reason, peerName: "OnePlus 11")
                let russian = StatusText.localized(english)
                XCTAssertNotEqual(russian, english, "Missing Russian StatusText translation for \(target.rawValue)/\(reason.rawValue)")
            }
        }
    }

    private func each(_ group: String, file: StaticString = #filePath, line: UInt = #line, _ check: ([String: Any]) throws -> Bool) throws {
        let list = try XCTUnwrap(vectors[group] as? [[String: Any]])
        XCTAssertGreaterThan(list.count, 5)
        let failed = list.filter { ((try? check($0)) ?? false) == false }.map { $0["name"] as? String ?? "unknown" }
        XCTAssertEqual(failed, [], "\(group) vectors mismatched", file: file, line: line)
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
