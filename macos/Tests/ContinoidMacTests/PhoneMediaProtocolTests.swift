import Foundation
import XCTest
@testable import ContinoidMac

/// protocol/test-vectors/phone-media-v1.json (`phone_media_draft1`, docs/protocol.md): what plays on the phone,
/// decoded here and on Android from the same vectors.
@MainActor
final class PhoneMediaProtocolTests: XCTestCase {
    private var vectors: [String: Any] = [:]

    override func setUpWithError() throws {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .appendingPathComponent("../../../protocol/test-vectors/phone-media-v1.json")
        vectors = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }

    func testStateVectors() throws {
        try each("state") { vector in
            let result: Any = PhoneNowPlaying.decode(plaintext(vector)).map { state in
                guard state.active else { return ["active": false] as [String: Any] }
                return [
                    "active": true,
                    "player": state.player,
                    "title": state.title,
                    "artist": state.artist,
                    "album": state.album,
                    "playing": state.playing,
                    "position": state.positionMs,
                    "duration": state.durationMs,
                    "canPlay": state.canPlay,
                    "canPause": state.canPause,
                    "canNext": state.canNext,
                    "canPrevious": state.canPrevious,
                ] as [String: Any]
            } ?? "reject"
            guard Self.same(result, vector["expect"]) else { return false }
            if let decoded = PhoneNowPlaying.decode(plaintext(vector)), decoded.active,
               let encoded = decoded.encoded(), let roundTrip = PhoneNowPlaying.decode(encoded) {
                XCTAssertEqual(roundTrip, decoded)
            }
            return true
        }
    }

    func testCommandVectors() throws {
        try each("command") { vector in
            let result: Any = PhoneMediaCommandPacket.decode(plaintext(vector)).map { packet in
                ["command": packet.command.rawValue] as [String: Any]
            } ?? "reject"
            guard Self.same(result, vector["expect"]) else { return false }
            if let decoded = PhoneMediaCommandPacket.decode(plaintext(vector)),
               let encoded = decoded.encoded(), let roundTrip = PhoneMediaCommandPacket.decode(encoded) {
                XCTAssertEqual(roundTrip, decoded)
            }
            return true
        }
    }

    func testAvailabilityFollowsTheSessionsActions() {
        var state = PhoneNowPlaying.inactive
        state = PhoneNowPlaying(
            active: true, player: "Music", title: "Track", artist: "", album: "", playing: true,
            positionMs: 0, durationMs: 0, canPlay: true, canPause: true, canNext: false, canPrevious: false
        )
        let remote = PhoneMediaRemote(defaults: UserDefaults(suiteName: "PhoneMediaProtocolTests")!)
        remote.receive(state, deviceID: "phone", deviceName: "OnePlus 11")
        remote.select(deviceID: "phone", name: "OnePlus 11")
        XCTAssertTrue(remote.canSend(.pause))
        XCTAssertFalse(remote.canSend(.play))
        XCTAssertFalse(remote.canSend(.next))
        XCTAssertFalse(remote.canSend(.previous))
        remote.receive(.inactive, deviceID: "phone", deviceName: "OnePlus 11")
        XCTAssertFalse(remote.canSend(.toggle))
    }

    func testPositionTextUsesMinutesOrHours() {
        var state = PhoneNowPlaying.inactive
        state = PhoneNowPlaying(
            active: true, player: "Music", title: "Track", artist: "", album: "", playing: true,
            positionMs: 219_000, durationMs: 254_000, canPlay: true, canPause: true, canNext: true, canPrevious: true
        )
        XCTAssertEqual(phoneMediaTime(219_000), "3:39")
        XCTAssertEqual(phoneMediaTime(3_723_000), "1:02:03")
        XCTAssertTrue(phoneMediaPositionText(state).contains("3:39"))
    }

    private func each(_ group: String, file: StaticString = #filePath, line: UInt = #line,
                      _ check: ([String: Any]) throws -> Bool) throws {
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
        let options: JSONSerialization.WritingOptions = [.sortedKeys, .fragmentsAllowed]
        guard let left = try? JSONSerialization.data(withJSONObject: result, options: options),
              let right = try? JSONSerialization.data(withJSONObject: expected, options: options) else { return false }
        return left == right
    }
}
