import AppKit
import SwiftUI
import XCTest
@testable import ContinoidMac

/// The menu-bar icon (MenuBarMark.swift): Continoid's laptop-and-phone logo as a template image, with the phone
/// filled once a phone is connected, and hiding it in Settings.
final class MenuBarMarkTests: XCTestCase {
    func testTheMarkIsATemplateAtMenuBarSize() {
        for connected in [false, true] {
            let image = MenuBarMark.image(connected: connected)
            XCTAssertTrue(image.isTemplate, "the menu bar tints it, so light and dark both work")
            XCTAssertEqual(image.size, NSSize(width: 18, height: 18))
        }
    }

    func testTheLaptopAndThePhoneAreBothDrawn() throws {
        let idle = MenuBarMark.image(connected: false)
        // The laptop's left edge, the base beyond the phone, and the phone's left edge.
        XCTAssertGreaterThan(try alpha(idle, x: 3, yUp: 9), 0.4)
        XCTAssertGreaterThan(try alpha(idle, x: 2, yUp: 5), 0.8)
        XCTAssertGreaterThan(try alpha(idle, x: 7, yUp: 7), 0.2)
        // Where the phone covers the laptop, nothing of the laptop shows.
        XCTAssertEqual(try alpha(idle, x: 9, yUp: 5), 0, accuracy: 0.02)
    }

    func testThePhoneFillsWhileConnected() throws {
        XCTAssertEqual(try alpha(MenuBarMark.image(connected: false), x: 9, yUp: 8), 0, accuracy: 0.02)
        XCTAssertGreaterThan(try alpha(MenuBarMark.image(connected: true), x: 9, yUp: 8), 0.9)
    }

    /// The menu bar draws the mark in a view, where y grows upwards. `colorAt` reads the bitmap from the top.
    private func alpha(_ image: NSImage, x: Int, yUp: Int) throws -> CGFloat {
        let rep = try XCTUnwrap(NSBitmapImageRep(
            bitmapDataPlanes: nil, pixelsWide: 18, pixelsHigh: 18, bitsPerSample: 8, samplesPerPixel: 4,
            hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0
        ))
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        NSColor.clear.setFill()
        NSRect(x: 0, y: 0, width: 18, height: 18).fill()
        image.draw(in: NSRect(x: 0, y: 0, width: 18, height: 18))
        NSGraphicsContext.restoreGraphicsState()
        return try XCTUnwrap(rep.colorAt(x: x, y: 17 - yUp)).alphaComponent
    }
}

/// Settings > General > Show icon in the menu bar.
@MainActor
final class MenuBarIconVisibilityTests: XCTestCase {
    func testTheStatusItemCanBeHiddenAndShownAgain() {
        _ = NSApplication.shared
        let controller = MenuBarStatusController(content: NSHostingController(rootView: AnyView(EmptyView())))
        defer { NSStatusBar.system.removeStatusItem(controller.statusItem) }
        XCTAssertFalse(controller.isIconHidden)
        XCTAssertTrue(controller.statusItem.isVisible)
        controller.isIconHidden = true
        XCTAssertFalse(controller.statusItem.isVisible)
        controller.isIconHidden = false
        XCTAssertTrue(controller.statusItem.isVisible)
    }

    func testTheHiddenChoiceDefaultsOffAndSurvivesARelaunch() {
        let key = "settings.menuBar.hidden"
        let saved = UserDefaults.standard.object(forKey: key)
        defer {
            if let saved { UserDefaults.standard.set(saved, forKey: key) }
            else { UserDefaults.standard.removeObject(forKey: key) }
        }
        UserDefaults.standard.removeObject(forKey: key)
        let settings = ContinoidSettings()
        XCTAssertFalse(settings.menuBarIconHidden, "the icon shows until it is hidden")
        settings.setMenuBarIconHidden(true)
        XCTAssertTrue(ContinoidSettings().menuBarIconHidden)
        settings.setMenuBarIconHidden(false)
        XCTAssertFalse(ContinoidSettings().menuBarIconHidden)
    }

    func testHidingTheIconDoesNotMoveContinoidIntoTheDock() {
        let app = NSApplication.shared
        let previousPolicy = app.activationPolicy()
        defer { _ = app.setActivationPolicy(previousPolicy) }

        MenuBarHost.setIconHidden(true)
        XCTAssertEqual(app.activationPolicy(), .accessory, "hiding the menu bar icon must not put Continoid in the Dock")
        MenuBarHost.setIconHidden(false)
        XCTAssertEqual(app.activationPolicy(), .accessory)
    }
}
