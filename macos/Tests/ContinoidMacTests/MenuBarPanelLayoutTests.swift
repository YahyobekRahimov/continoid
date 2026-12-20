import AppKit
import SwiftUI
import XCTest
@testable import ContinoidMac

final class MenuBarPanelLayoutTests: XCTestCase {
    @MainActor func testCompactPanelRejectsStaleTallWindowProposal() {
        let host = NSHostingController(rootView: fixture(height: 120, transfers: 10))
        let natural = host.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 400))
        let stale = host.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1800))
        XCTAssertEqual(natural.width, StreamPanelView.width, accuracy: 0.5)
        XCTAssertLessThan(natural.height, 250)
        XCTAssertEqual(stale.height, natural.height, accuracy: 0.5)
    }

    @MainActor func testPanelShrinksAfterRepeatedConnectionStateChanges() {
        let host = NSHostingController(rootView: fixture(height: 120, transfers: 10))
        let proposal = NSSize(width: StreamPanelView.width, height: 1800)
        let compact = host.sizeThatFits(in: proposal)
        for _ in 0..<5 {
            host.rootView = fixture(height: 480, transfers: 10)
            let expanded = host.sizeThatFits(in: proposal)
            XCTAssertGreaterThan(expanded.height, compact.height + 300)
            host.rootView = fixture(height: 120, transfers: 10)
            XCTAssertEqual(host.sizeThatFits(in: proposal).height, compact.height, accuracy: 0.5)
        }
    }

    @MainActor func testTransferHistoryRowDoesNotExpandVertically() {
        let host = NSHostingController(rootView: fixture(height: 120, transfers: 0))
        let proposal = NSSize(width: StreamPanelView.width, height: 1800)
        let withoutHistory = host.sizeThatFits(in: proposal)
        host.rootView = fixture(height: 120, transfers: 10)
        let withHistory = host.sizeThatFits(in: proposal)
        XCTAssertGreaterThan(withHistory.height, withoutHistory.height)
        XCTAssertLessThan(withHistory.height - withoutHistory.height, 60)
        host.rootView = fixture(height: 120, transfers: 0)
        XCTAssertEqual(host.sizeThatFits(in: proposal).height, withoutHistory.height, accuracy: 0.5)
    }

    @MainActor func testUnpairedDevicesAndAllowPairingStayHiddenOncePairedUntilAddIsClicked() {
        let pairedRing = DeviceRing(id: "dev-1", deviceID: "dev-1", name: "Xiaomi Poco", state: .connected, trusted: true, platform: "android", peer: nil)
        let nearbyUnpaired = DeviceRing(
            id: "peer:naman",
            deviceID: nil,
            name: "Naman",
            state: .nearby,
            trusted: false,
            platform: "android",
            peer: DiscoveredPeer(serviceName: "Naman", deviceIDHint: "naman-id", deviceNameHint: "Naman", platformHint: "android", protocolVersionHint: 2, host: "10.0.0.5", port: 4000)
        )

        var unpairedModel = PanelModel()
        unpairedModel.rings = [nearbyUnpaired]
        XCTAssertFalse(unpairedModel.hasPairedDevice)
        XCTAssertEqual(unpairedModel.visibleRings(showingAddDevice: false), [nearbyUnpaired])
        XCTAssertTrue(unpairedModel.showsAllowPairing(showingAddDevice: false))

        var pairedModel = PanelModel()
        pairedModel.rings = [pairedRing, nearbyUnpaired]
        XCTAssertTrue(pairedModel.hasPairedDevice)
        XCTAssertEqual(pairedModel.visibleRings(showingAddDevice: false), [pairedRing])
        XCTAssertFalse(pairedModel.showsAllowPairing(showingAddDevice: false))
        XCTAssertFalse(pairedModel.showsAddDeviceControls(showingAddDevice: false))

        XCTAssertEqual(pairedModel.visibleRings(showingAddDevice: true), [pairedRing, nearbyUnpaired])
        XCTAssertTrue(pairedModel.showsAllowPairing(showingAddDevice: true))
        XCTAssertTrue(pairedModel.showsAddDeviceControls(showingAddDevice: true))
        XCTAssertTrue(unpairedModel.showsAddDeviceControls(showingAddDevice: false))

        pairedModel.pairingArmedSeconds = 110
        XCTAssertEqual(pairedModel.visibleRings(showingAddDevice: false), [pairedRing, nearbyUnpaired])
        XCTAssertTrue(pairedModel.showsAllowPairing(showingAddDevice: false))

        var compactModel = PanelModel()
        compactModel.state = .connected(deviceID: "dev-1", peerName: "Xiaomi Poco")
        compactModel.rings = [pairedRing, nearbyUnpaired]
        let compactHost = NSHostingController(rootView: BrandRoot(reduceMotion: true) {
            StreamPanelView(model: compactModel, actions: PanelActions(), showingAddDevice: false)
        })
        let compactSize = compactHost.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1400))
        let expandedHost = NSHostingController(rootView: BrandRoot(reduceMotion: true) {
            StreamPanelView(model: compactModel, actions: PanelActions(), showingAddDevice: true)
        })
        let expandedSize = expandedHost.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1400))
        var expandedModel = compactModel
        expandedModel.batteries = ["dev-1": RemoteBatteryStatus(level: 58, isCharging: true)]
        expandedModel.rediscoverStatus = "Looking for devices\u{2026}"
        let statusHost = NSHostingController(rootView: BrandRoot(reduceMotion: true) {
            StreamPanelView(model: expandedModel, actions: PanelActions(), showingAddDevice: false)
        })
        let statusSize = statusHost.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1400))
        XCTAssertFalse(compactModel.showsAddDeviceControls(showingAddDevice: false))
        XCTAssertGreaterThan(expandedSize.height, compactSize.height + 20)
        XCTAssertGreaterThan(statusSize.height, compactSize.height)
    }

    @MainActor func testPhoneInitiatedQuietModesAppearAndClearWithoutControlAccess() {
        var model = PanelModel()
        model.state = .connected(deviceID: "phone", peerName: "Pixel")
        model.rings = [DeviceRing(id: "phone", deviceID: "phone", name: "Pixel", state: .connected,
                                  trusted: true, platform: "android", peer: nil)]
        // Keep another live card visible so the activity empty state stays hidden throughout.
        model.receivedLink = "https://example.org"
        func height(_ entries: [PhoneQuietDisplay]) -> CGFloat {
            model.phoneQuietStates = entries
            let host = NSHostingController(rootView: BrandRoot(reduceMotion: true) {
                StreamPanelView(model: model, actions: PanelActions())
            })
            let size = host.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1400))
            XCTAssertEqual(size.width, StreamPanelView.width, accuracy: 0.5)
            return size.height
        }
        func phone(dnd: Bool, ringer: PhoneRingerMode, shared: Bool = false) -> PhoneQuietDisplay {
            let packet = PhoneQuietStatusPacket(dndAccess: false, dndActive: dnd, dndOwned: false,
                                                dndRemainingMs: nil, ringerMode: ringer,
                                                silenceOwned: false, silenceRemainingMs: nil)
            return PhoneQuietDisplay(deviceID: "phone", deviceName: "Pixel",
                                     state: PhoneQuietState(status: packet), sharedDndActive: shared)
        }

        let base = height([])
        let dnd = height([phone(dnd: true, ringer: .normal)])
        XCTAssertGreaterThan(dnd, base + 40)
        // Android can set the ringer to silent as a side effect of DND.
        XCTAssertEqual(height([phone(dnd: true, ringer: .silent, shared: true)]), dnd, accuracy: 0.5)
        XCTAssertGreaterThan(height([phone(dnd: true, ringer: .vibrate)]), dnd + 40)
        XCTAssertGreaterThan(height([phone(dnd: false, ringer: .silent)]), base + 40)
        XCTAssertGreaterThan(height([phone(dnd: false, ringer: .vibrate)]), base + 40)
        XCTAssertEqual(height([phone(dnd: false, ringer: .normal, shared: true)]), base, accuracy: 0.5)

        let focusOnly = PhoneQuietDisplay(deviceID: "phone", deviceName: "Pixel", state: nil, sharedDndActive: true)
        XCTAssertEqual(height([focusOnly]), dnd, accuracy: 0.5)
        XCTAssertNil(model.targetQuietState)
        XCTAssertEqual(height([]), base, accuracy: 0.5)
    }

    @MainActor func testQuietControlsGridAndLiveCardsLayoutAtPanelWidth() {
        let baseNow = Date(timeIntervalSince1970: 1_763_200_000)
        var model = PanelModel()
        model.now = baseNow
        model.state = .connected(deviceID: "dev-1", peerName: "OnePlus 11")
        model.rings = [DeviceRing(id: "dev-1", deviceID: "dev-1", name: "OnePlus 11", state: .connected, trusted: true, platform: "android", peer: nil)]
        model.available = Set(ContinoidFeature.allCases)
        model.phoneQuietAvailability = ["dev-1": .ready, "dev-2": .disabled]

        let baseHost = NSHostingController(rootView: BrandRoot(reduceMotion: true) {
            StreamPanelView(model: model, actions: PanelActions())
        })
        let baseSize = baseHost.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1400))
        XCTAssertEqual(baseSize.width, StreamPanelView.width, accuracy: 0.5)

        let packet = PhoneQuietStatusPacket(
            dndAccess: true,
            dndActive: true,
            dndOwned: true,
            dndRemainingMs: 872_000,
            ringerMode: .vibrate,
            silenceOwned: true,
            silenceRemainingMs: 1_785_000
        )
        model.phoneQuietStates = [
            PhoneQuietDisplay(deviceID: "dev-1", deviceName: "OnePlus 11", state: PhoneQuietState(status: packet, receivedAt: baseNow))
        ]
        // Fallback resolves target quiet state from `.connected` even when `targetDeviceID` is nil.
        XCTAssertEqual(model.targetQuietAvailability, .ready)
        XCTAssertEqual(model.targetQuietState?.dndActive, true)
        XCTAssertEqual(model.targetQuietState?.ringerMode, .vibrate)
        model.targetDeviceID = "dev-2"
        XCTAssertEqual(model.targetQuietAvailability, .disabled)
        XCTAssertNil(model.targetQuietState)
        model.targetDeviceID = "dev-1"
        XCTAssertEqual(model.targetQuietState?.dndActive, true)
        model.call = RemoteCallStatus(
            notificationID: "call-1",
            deviceID: "dev-1",
            applicationName: "Phone",
            caller: "Anna Kapoor",
            detail: "Ongoing call",
            type: "ongoing",
            actions: [
                RemoteCallAction(id: "mute", title: "Mute", role: .mute, isActive: true, isEnabled: true, isAuthoritative: true),
                RemoteCallAction(id: "speaker", title: "Speaker", role: .speaker, isActive: false, isEnabled: true, isAuthoritative: true),
                RemoteCallAction(id: "hold", title: "Hold", role: .hold, isActive: false, isEnabled: true, isAuthoritative: true),
                RemoteCallAction(id: "hang", title: "Hang Up", role: .hangUp, isActive: nil, isEnabled: true, isAuthoritative: true),
            ]
        )

        let liveHost = NSHostingController(rootView: BrandRoot(reduceMotion: true) {
            StreamPanelView(model: model, actions: PanelActions())
        })
        let liveSize = liveHost.sizeThatFits(in: NSSize(width: StreamPanelView.width, height: 1400))
        XCTAssertEqual(liveSize.width, StreamPanelView.width, accuracy: 0.5)
        XCTAssertGreaterThan(liveSize.height, baseSize.height + 160)
        XCTAssertLessThan(liveSize.height, 900)
    }

    @MainActor private func fixture(height: CGFloat, transfers: Int) -> some View {
        MenuBarPanelSurface {
            VStack(alignment: .leading, spacing: 14) {
                Color.clear.frame(height: height)
                if transfers > 0 { FileTransfersSummaryButton(count: transfers, action: {}) }
            }
            .padding(16)
        }
    }
}
