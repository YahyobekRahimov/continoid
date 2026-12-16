import AppKit

/// The menu-bar icon: Continoid's logo (a laptop with a phone in front of it, Logo.png and ContinoidMark.png)
/// reduced to a template image, so macOS tints it for a light or dark menu bar. As in the logo, the phone is
/// knocked out of the laptop's line, and its camera dot stays visible. Connected fills the phone, the same
/// difference the old link.circle and link.circle.fill symbols drew.
enum MenuBarMark {
    static let size = NSSize(width: 18, height: 18)

    /// A template image: only its alpha is used, so the menu bar decides the colour.
    static func image(connected: Bool) -> NSImage {
        let image = NSImage(size: size, flipped: false) { _ in
            draw(connected: connected)
            return true
        }
        image.isTemplate = true
        return image
    }

    /// Geometry in an 18 × 18 box, the logo's proportions at menu-bar size: the base is wider than the screen
    /// and the phone sits centred in front, reaching below the base.
    private static func draw(connected: Bool) {
        let background = NSRect(origin: .zero, size: size)
        let baseY: CGFloat = 5.6
        let laptop = NSBezierPath(
            roundedRect: NSRect(x: 3.0, y: baseY, width: 12.0, height: 7.5),
            xRadius: 1.1, yRadius: 1.1
        )
        laptop.lineWidth = 1.1
        let base = NSBezierPath()
        base.move(to: NSPoint(x: 1.2, y: baseY))
        base.line(to: NSPoint(x: 16.8, y: baseY))
        base.lineWidth = 1.5
        base.lineCapStyle = .round

        let phoneRect = NSRect(x: 6.9, y: 3.7, width: 4.2, height: 8.4)
        let phone = NSBezierPath(roundedRect: phoneRect, xRadius: 1.05, yRadius: 1.05)
        phone.lineWidth = 1.1
        let camera = NSRect(x: 8.75, y: 10.55, width: 0.8, height: 0.8)

        // The laptop is drawn everywhere except where the phone covers it, so the two lines never cross.
        let knock = phoneRect.insetBy(dx: -1.0, dy: -1.0)
        let clip = NSBezierPath(rect: background)
        clip.appendRoundedRect(knock, xRadius: 1.6, yRadius: 1.6)
        clip.windingRule = .evenOdd
        NSGraphicsContext.saveGraphicsState()
        clip.addClip()
        NSColor.black.setStroke()
        laptop.stroke()
        base.stroke()
        NSGraphicsContext.restoreGraphicsState()

        if connected {
            NSColor.black.setFill()
            phone.fill()
            // The camera stays a hole, as it is in the logo.
            NSGraphicsContext.saveGraphicsState()
            NSColor.clear.setFill()
            camera.fill(using: .clear)
            NSGraphicsContext.restoreGraphicsState()
        } else {
            NSColor.black.setStroke()
            phone.stroke()
            NSColor.black.setFill()
            camera.fill()
        }
    }
}
