import XCTest
@testable import ContinoidMac

final class DeviceNameSyncTests: XCTestCase {
    func testDecodeDeviceNamePayloadValidatesAndSanitizes() {
        XCTAssertEqual(decodeDeviceNamePayload(Data(#"{"version":1,"deviceName":"  Pixel 10 Pro\u202E  "}"#.utf8)), "Pixel 10 Pro")
        XCTAssertEqual(decodeDeviceNamePayload(Data(("{\"version\":1,\"deviceName\":\"" + String(repeating: "a", count: 80) + "\"}").utf8))?.count, 64)
        XCTAssertNil(decodeDeviceNamePayload(Data(#"{"version":2,"deviceName":"Pixel 10"}"#.utf8)))
        XCTAssertNil(decodeDeviceNamePayload(Data(#"{"version":1,"deviceName":"   "}"#.utf8)))
        XCTAssertNil(decodeDeviceNamePayload(Data(#"{"version":1,"deviceName":123}"#.utf8)))
        XCTAssertNil(decodeDeviceNamePayload(Data(#"not json"#.utf8)))
    }

    func testDeviceNameFeatureFlagDecodedFromFeaturesUpdate() {
        let withKey = Data(#"{"version":1,"features":{"device_name_draft1":true}}"#.utf8)
        let withoutKey = Data(#"{"version":1,"features":{"clipboard":true}}"#.utf8)
        XCTAssertTrue(decodeFeatureFlag(withKey, deviceNameFeatureKey))
        XCTAssertFalse(decodeFeatureFlag(withoutKey, deviceNameFeatureKey))
    }

    @MainActor
    func testPhoneMediaRemoteUpdatesSelectedAndCachedDeviceName() {
        let media = PhoneMediaRemote(defaults: UserDefaults(suiteName: "DeviceNameSyncTests.\(UUID().uuidString)")!)
        let id = "11111111-1111-1111-1111-111111111111"
        media.select(deviceID: id, name: "Old Phone")
        media.receive(PhoneNowPlaying(active: true, player: "Player", title: "Track", artist: "Artist", album: "Album", playing: true,
                                      positionMs: 1000, durationMs: 2000, canPlay: true, canPause: true, canNext: true, canPrevious: true, canSeek: true, artwork: nil),
                      deviceID: id, deviceName: "Old Phone")
        XCTAssertEqual(media.deviceName, "Old Phone")

        media.updateDeviceName("New Phone", for: id)
        XCTAssertEqual(media.deviceName, "New Phone")

        media.select(deviceID: nil, name: nil)
        media.select(deviceID: id, name: "Old Phone")
        XCTAssertEqual(media.deviceName, "New Phone")
    }
}
