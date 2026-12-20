import CMacVirtualDisplay
import CoreGraphics
import CryptoKit
import Foundation
import os

/// The lifetime of the native object is the lifetime of the connected macOS monitor.
@MainActor
struct MacVirtualDisplay {
    let display: MacDisplayInfo
    let lease: AnyObject

    static var supported: Bool { ContinoidVirtualDisplaySupported() }

    static func create(deviceID: String, size: ExtendedDisplaySize) async -> MacVirtualDisplay? {
        var id = kCGNullDirectDisplay
        let serial = SHA256.hash(data: Data(deviceID.utf8)).prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        let name = L10n.text("display.extended.name", fallback: "Continoid Tablet")
        guard let lease = ContinoidCreateVirtualDisplay(name, UInt32(size.width), UInt32(size.height), max(1, serial), &id) else {
            ContinoidLog.screen.error("virtual display creation failed size=\(size.width, privacy: .public)x\(size.height, privacy: .public)")
            return nil
        }
        // WindowServer registers modes asynchronously while the application is running. Wait without
        // blocking its reconfiguration callbacks, and leave promptly if the viewer disconnects.
        for _ in 0..<40 {
            if Task.isCancelled { return nil }
            if CGDisplayIsActive(id) == 1 {
                guard id != CGMainDisplayID(), CGDisplayIsInMirrorSet(id) == 0 else { return nil }
                if let mode = CGDisplayCopyDisplayMode(id), mode.pixelWidth == size.width, mode.pixelHeight == size.height {
                    let bounds = CGDisplayBounds(id)
                    if !bounds.isEmpty {
                        return MacVirtualDisplay(display: MacDisplayInfo(id: id, name: name, bounds: bounds,
                                                                       pixelWidth: mode.pixelWidth, pixelHeight: mode.pixelHeight), lease: lease)
                    }
                }
                // WindowServer may choose a smaller default. Select the exact raster the tablet requested.
                let options = [kCGDisplayShowDuplicateLowResolutionModes as String: true] as CFDictionary
                if let modes = CGDisplayCopyAllDisplayModes(id, options) as? [CGDisplayMode],
                   let target = modes.first(where: { $0.pixelWidth == size.width && $0.pixelHeight == size.height }) {
                    _ = CGDisplaySetDisplayMode(id, target, nil)
                }
            }
            do { try await Task.sleep(nanoseconds: 50_000_000) } catch { return nil }
        }
        ContinoidLog.screen.error("virtual display mode not ready id=\(id, privacy: .public) size=\(size.width, privacy: .public)x\(size.height, privacy: .public)")
        return nil
    }
}
