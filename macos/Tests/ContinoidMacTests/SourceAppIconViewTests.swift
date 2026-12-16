import AppKit
import XCTest
@testable import ContinoidMac

@MainActor
final class SourceAppIconViewTests: XCTestCase {
    func testSourceAppIconCacheDecodesValidPNGAndRejectsGarbage() {
        let rep = NSBitmapImageRep(
            bitmapDataPlanes: nil,
            pixelsWide: 24,
            pixelsHigh: 24,
            bitsPerSample: 8,
            samplesPerPixel: 4,
            hasAlpha: true,
            isPlanar: false,
            colorSpaceName: .deviceRGB,
            bytesPerRow: 0,
            bitsPerPixel: 0
        )
        XCTAssertNotNil(rep)
        let png = rep?.representation(using: .png, properties: [:])
        XCTAssertNotNil(png)
        if let png {
            let image = SourceAppIconCache.image(for: png)
            XCTAssertNotNil(image)
            XCTAssertGreaterThan(image?.size.width ?? 0, 0)
        }
        XCTAssertNil(SourceAppIconCache.image(for: Data("not-an-image".utf8)))
    }

    func testSourceAppIconFallbackMatchesKnownAppKinds() {
        XCTAssertEqual(
            SourceAppIconView(iconData: nil, packageName: "com.google.android.gm", applicationName: "Gmail").fallbackSymbolName,
            "envelope.fill"
        )
        XCTAssertEqual(
            SourceAppIconView(iconData: nil, packageName: "com.google.android.dialer", applicationName: "Phone", isCall: true).fallbackSymbolName,
            "phone.fill"
        )
        XCTAssertEqual(
            SourceAppIconView(iconData: nil, packageName: "com.google.android.apps.messaging", applicationName: "Messages").fallbackSymbolName,
            "message.fill"
        )
        XCTAssertEqual(
            SourceAppIconView(iconData: nil, packageName: "com.whatsapp", applicationName: "WhatsApp").fallbackSymbolName,
            "phone.bubble.left.fill"
        )
        XCTAssertEqual(
            SourceAppIconView(iconData: nil, packageName: "com.example.other", applicationName: "Calendar").fallbackSymbolName,
            "bell.fill"
        )
    }
}
