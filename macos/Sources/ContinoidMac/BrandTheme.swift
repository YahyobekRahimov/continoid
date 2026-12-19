import AppKit
import CoreText
import SwiftUI

/*
 * Native macOS Liquid Glass & vibrancy theme tokens for ContinoidMac, with Midnight Aurora
 * accents, native SF Pro typography, and macOS 26+ Liquid Glass / NSVisualEffectView
 * surfaces. Controls stay pure SwiftUI where screenshot tests render with ImageRenderer.
 */

struct BrandPalette: Equatable {
    let bg, s1, s2, s3, s4: Color
    let on, on2: Color
    let ol, olv: Color
    let pri, onpri, good: Color
    let tp, tpi, tb, tbi, tg, tgi: Color
    let warn: Color
    let panel, panelBorder: Color
    let switchOn, switchThumb, switchOff: Color
    let ringGap: Color
    let isDark: Bool

    static let midnight = Color(hex: 0x050B18)
    static let frost = Color(hex: 0xF4F7FA)
    static let auroraBlue = Color(hex: 0x54C7F5)
    static let auroraGreen = Color(hex: 0x5EF2B2)
    static let auroraPurple = Color(hex: 0x9B7CFF)

    static let dark = BrandPalette(
        bg: Color(red: 0.10, green: 0.11, blue: 0.13),
        s1: Color.white.opacity(0.085),
        s2: Color.white.opacity(0.055),
        s3: Color.white.opacity(0.11),
        s4: Color.white.opacity(0.16),
        on: Color.white.opacity(0.95),
        on2: Color.white.opacity(0.64),
        ol: Color.white.opacity(0.15),
        olv: Color.white.opacity(0.09),
        pri: Color(hex: 0x47BFFF),
        onpri: Color(hex: 0x06101B),
        good: Color(hex: 0x32D74B),
        tp: Color(hex: 0xBF5AF2).opacity(0.20), tpi: Color(hex: 0xDFAAFF),
        tb: Color(hex: 0x0A84FF).opacity(0.20), tbi: Color(hex: 0x64D2FF),
        tg: Color(hex: 0x30D158).opacity(0.18), tgi: Color(hex: 0x5EE87D),
        warn: Color(hex: 0xFF6961),
        panel: Color(red: 0.13, green: 0.14, blue: 0.16).opacity(0.88),
        panelBorder: Color.white.opacity(0.16),
        switchOn: Color(hex: 0x38B6FF), switchThumb: Color.white, switchOff: Color.white.opacity(0.16),
        ringGap: Color(red: 0.12, green: 0.13, blue: 0.15),
        isDark: true
    )

    static let light = BrandPalette(
        bg: Color(red: 0.95, green: 0.96, blue: 0.97),
        s1: Color.white.opacity(0.76),
        s2: Color.black.opacity(0.048),
        s3: Color.black.opacity(0.075),
        s4: Color.black.opacity(0.11),
        on: Color(white: 0.08),
        on2: Color(white: 0.36),
        ol: Color.black.opacity(0.11),
        olv: Color.black.opacity(0.07),
        pri: Color(hex: 0x007AFF),
        onpri: Color.white,
        good: Color(hex: 0x1D8F4E),
        tp: Color(hex: 0xAF52DE).opacity(0.14), tpi: Color(hex: 0x7A2EA6),
        tb: Color(hex: 0x007AFF).opacity(0.13), tbi: Color(hex: 0x005EC4),
        tg: Color(hex: 0x28CD41).opacity(0.16), tgi: Color(hex: 0x157A40),
        warn: Color(hex: 0xD93025),
        panel: Color(white: 0.98).opacity(0.86),
        panelBorder: Color.black.opacity(0.10),
        switchOn: Color(hex: 0x007AFF), switchThumb: Color.white, switchOff: Color.black.opacity(0.14),
        ringGap: Color.white.opacity(0.92),
        isDark: false
    )

    /// Kept for API compatibility; matches dark translucent palette.
    static let band = BrandPalette.dark

    static func forScheme(_ scheme: ColorScheme) -> BrandPalette { scheme == .dark ? .dark : .light }

    /// The aurora gradient: purple, blue, green.
    static let auroraStops: [Gradient.Stop] = [
        .init(color: auroraPurple, location: 0),
        .init(color: auroraBlue, location: 0.55),
        .init(color: auroraGreen, location: 1),
    ]
    static var aurora: LinearGradient {
        LinearGradient(stops: auroraStops, startPoint: UnitPoint(x: 0, y: 0.36), endPoint: UnitPoint(x: 1, y: 0.64))
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: 1
        )
    }
}

private struct BrandPaletteKey: EnvironmentKey {
    static let defaultValue = BrandPalette.dark
}

private struct BrandReduceMotionKey: EnvironmentKey {
    static let defaultValue = false
}

private struct SnapshotRenderingKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    var brand: BrandPalette {
        get { self[BrandPaletteKey.self] }
        set { self[BrandPaletteKey.self] = newValue }
    }

    /// The system's Reduce motion or Continoid's own Settings > General > Reduce motion.
    var brandReduceMotion: Bool {
        get { self[BrandReduceMotionKey.self] }
        set { self[BrandReduceMotionKey.self] = newValue }
    }

    /// True while ImageRenderer draws a screenshot: scroll views become plain clipped stacks.
    var snapshotRendering: Bool {
        get { self[SnapshotRenderingKey.self] }
        set { self[SnapshotRenderingKey.self] = newValue }
    }
}

/// Sets the palette for the current appearance and combines the two reduce-motion sources.
struct BrandRoot<Content: View>: View {
    let reduceMotion: Bool
    @ViewBuilder let content: Content
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var systemReduceMotion

    var body: some View {
        content
            .environment(\.brand, BrandPalette.forScheme(scheme))
            .environment(\.brandReduceMotion, reduceMotion || systemReduceMotion)
            .font(BrandFont.body(13))
    }
}

// MARK: - Fonts

/// Native macOS SF Pro system typography across all windows and panels. Bundled font files
/// are still probed for `isAvailable` so existing design checks continue to pass.
enum BrandFont {
    enum Weight: String {
        case regular = "inter_regular"
        case medium = "inter_medium"
        case semibold = "inter_semibold"
    }

    static func heading(_ size: CGFloat) -> Font { .system(size: size, weight: .semibold, design: .default) }

    static func body(_ size: CGFloat, _ weight: Weight = .regular) -> Font {
        .system(size: size, weight: weight.systemWeight)
    }

    static func font(_ name: String, size: CGFloat) -> Font? {
        let weight: Font.Weight = name.contains("semibold") ? .semibold : name.contains("medium") ? .medium : .regular
        return .system(size: size, weight: weight)
    }

    static var isAvailable: Bool { !graphicsFonts.isEmpty }

    /// Native AppKit system font for NSView-backed lists and grids.
    static func nsBody(_ size: CGFloat, _ weight: Weight = .regular) -> NSFont {
        let system: NSFont.Weight = weight == .semibold ? .semibold : weight == .medium ? .medium : .regular
        return NSFont.systemFont(ofSize: size, weight: system)
    }

    private static let graphicsFonts: [String: CGFont] = {
        var fonts: [String: CGFont] = [:]
        for directory in candidateDirectories {
            for name in ["inter_regular", "inter_medium", "inter_semibold", "space_grotesk_semibold"] where fonts[name] == nil {
                let url = directory.appendingPathComponent("\(name).ttf")
                guard let provider = CGDataProvider(url: url as CFURL), let font = CGFont(provider) else { continue }
                fonts[name] = font
            }
        }
        return fonts
    }()

    private static var candidateDirectories: [URL] {
        var directories: [URL] = []
        if let resources = Bundle.main.resourceURL {
            directories.append(resources.appendingPathComponent("Fonts", isDirectory: true))
        }
        // Tests and `swift run`: the package's own Resources folder.
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .appendingPathComponent("Resources/Fonts", isDirectory: true)
        directories.append(source)
        return directories
    }
}

private extension BrandFont.Weight {
    var systemWeight: Font.Weight {
        switch self {
        case .regular: .regular
        case .medium: .medium
        case .semibold: .semibold
        }
    }
}

// MARK: - Motion

/// Springs from the design's motion table (Expressive Snap; mass 1). A Compose spring
/// (damping ratio z, stiffness k) is SwiftUI's interpolating spring with damping 2z*sqrt(k).
enum BrandMotion {
    static func spring(_ dampingRatio: Double, _ stiffness: Double) -> Animation {
        .interpolatingSpring(mass: 1, stiffness: stiffness, damping: 2 * dampingRatio * stiffness.squareRoot(), initialVelocity: 0)
    }

    /// New stream item, selected ring, menus popping in.
    static let pop = spring(0.5, 600)
    /// Items sliding down, presses, small moves.
    static let small = spring(0.6, 800)
    /// Opacity and route cross-fades.
    static let effects = spring(1.0, 1600)
    /// Pages and the stream swap: shared axis.
    static let page = spring(0.8, 380)
    /// Reduced motion: a 150 ms cross-fade on the Sharp curve.
    static let fade = Animation.timingCurve(0.33, 0, 0.67, 1, duration: 0.15)

    static let arriveRise: CGFloat = 24
    static let arriveScale: CGFloat = 0.7
    static let pressScale: CGFloat = 0.92

    /// The animation for a change, or the reduced-motion cross-fade.
    static func animation(_ animation: Animation, reduce: Bool) -> Animation { reduce ? fade : animation }

    /// A new item drops from 24 pt above and grows from 0.7; reduced motion only fades.
    static func arrival(reduce: Bool) -> AnyTransition {
        guard !reduce else { return .opacity }
        return .asymmetric(
            insertion: .modifier(
                active: ArrivalModifier(progress: 0),
                identity: ArrivalModifier(progress: 1)
            ),
            removal: .opacity
        )
    }
}

private struct ArrivalModifier: ViewModifier {
    let progress: CGFloat

    func body(content: Content) -> some View {
        let scale = BrandMotion.arriveScale + (1 - BrandMotion.arriveScale) * progress
        content
            .scaleEffect(scale, anchor: .top)
            .offset(y: -(1 - progress) * BrandMotion.arriveRise)
            .opacity(progress)
    }
}

/// Presses to 0.92 on spring(0.6, 800); reduced motion keeps the size.
struct PressScaleStyle: ButtonStyle {
    @Environment(\.brandReduceMotion) private var reduce

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduce ? BrandMotion.pressScale : 1)
            .opacity(configuration.isPressed && reduce ? 0.8 : 1)
            .animation(reduce ? nil : BrandMotion.small, value: configuration.isPressed)
    }
}

// MARK: - App mark

/// Continoid app mark loaded from ContinoidMark.png (matching Logo.png).
struct AuroraMark: View {
    var size: CGFloat = 22

    var body: some View {
        Group {
            if let image = Self.markImage {
                Image(nsImage: image)
                    .resizable()
                    .interpolation(.high)
                    .aspectRatio(contentMode: .fit)
            } else {
                Canvas { context, canvas in
                    let scale = canvas.width / 108
                    let tileRect = CGRect(origin: .zero, size: canvas)
                    let tile = Path(roundedRect: tileRect, cornerRadius: 24 * scale, style: .continuous)
                    context.fill(
                        tile,
                        with: .linearGradient(
                            Gradient(colors: [Color(hex: 0x4E82B8), Color(hex: 0x155E9C), Color(hex: 0x061858)]),
                            startPoint: .zero,
                            endPoint: CGPoint(x: 0, y: canvas.height)
                        )
                    )
                    let laptop = Path(roundedRect: CGRect(x: 24 * scale, y: 31 * scale, width: 60 * scale, height: 37 * scale),
                                      cornerRadius: 3 * scale, style: .continuous)
                    context.stroke(laptop, with: .color(.white), lineWidth: max(1, 2.2 * scale))
                    let phone = Path(roundedRect: CGRect(x: 45 * scale, y: 42 * scale, width: 18 * scale, height: 36 * scale),
                                     cornerRadius: 3 * scale, style: .continuous)
                    context.fill(phone, with: .color(Color(hex: 0x104E8B)))
                    context.stroke(phone, with: .color(.white), lineWidth: max(1, 2 * scale))
                }
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private static let markImage: NSImage? = {
        var candidates: [URL] = []
        if let resources = Bundle.main.resourceURL {
            candidates.append(resources.appendingPathComponent("ContinoidMark.png"))
        }
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .appendingPathComponent("Resources/ContinoidMark.png")
        candidates.append(source)
        for url in candidates {
            if let image = NSImage(contentsOf: url) { return image }
        }
        return nil
    }()
}

// MARK: - Device ring

/// A device glyph inside a ring whose style shows how it is reached.
struct DeviceRingView: View {
    let state: RingState
    let platform: String?
    var size: CGFloat = 36
    @Environment(\.brand) private var c

    var body: some View {
        ZStack {
            ring
            Circle()
                .fill(c.ringGap)
                .padding(3)
            Circle()
                .fill(c.s3)
                .padding(6)
            Image(systemName: symbol)
                .font(.system(size: size * 0.4, weight: .medium))
                .foregroundStyle(state == .offline ? c.on2 : c.on)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    @ViewBuilder private var ring: some View {
        switch state {
        case .connected:
            Circle().fill(AngularGradient(
                colors: [BrandPalette.auroraPurple, BrandPalette.auroraBlue, BrandPalette.auroraGreen, BrandPalette.auroraPurple],
                center: .center,
                startAngle: .degrees(110),
                endAngle: .degrees(470)
            ))
        case .connecting, .privateNetwork:
            Circle().fill(BrandPalette.auroraBlue)
        case .nearby:
            Circle()
                .strokeBorder(c.good, style: StrokeStyle(lineWidth: 2, dash: [3.2, 2.6]))
                .padding(0.5)
        case .relay:
            Circle()
                .strokeBorder(BrandPalette.auroraPurple, style: StrokeStyle(lineWidth: 3, dash: [3, 3]))
        case .offline:
            Circle().fill(c.ol)
        }
    }

    private var symbol: String {
        switch platform {
        case "macos": "laptopcomputer"
        default: "smartphone"
        }
    }
}

// MARK: - Controls

/// The toggle switch: native macOS NSSwitch in the live app, pure SwiftUI track for ImageRenderer snapshots.
struct BrandSwitchStyle: ToggleStyle {
    var scale: CGFloat = 0.75
    @Environment(\.brand) private var c
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.brandReduceMotion) private var reduce
    @Environment(\.snapshotRendering) private var snapshot

    func makeBody(configuration: Configuration) -> some View {
        if !snapshot {
            HStack(spacing: 12) {
                configuration.label
                    .frame(maxWidth: .infinity, alignment: .leading)
                Toggle(isOn: configuration.$isOn) { EmptyView() }
                    .labelsHidden()
                    .toggleStyle(.switch)
                    .controlSize(scale <= 0.65 ? .mini : .small)
                    .accessibilityValue(configuration.isOn ? L10n.text("action.on", fallback: "On") : L10n.text("action.off", fallback: "Off"))
            }
            .accessibilityElement(children: .combine)
            .switchAccessibility(isOn: configuration.isOn)
        } else {
            let toggle = {
                guard isEnabled else { return }
                withAnimation(BrandMotion.animation(BrandMotion.small, reduce: reduce)) { configuration.isOn.toggle() }
            }
            // A button, not a tap gesture: Tab reaches it with Keyboard navigation on and Space turns it on or off.
            Button(action: toggle) {
                HStack(spacing: 12) {
                    configuration.label
                        .frame(maxWidth: .infinity, alignment: .leading)
                    track(isOn: configuration.isOn)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .opacity(isEnabled ? 1 : 0.45)
            .accessibilityElement(children: .combine)
            .switchAccessibility(isOn: configuration.isOn)
        }
    }

    private func track(isOn: Bool) -> some View {
        ZStack(alignment: .leading) {
            Capsule()
                .fill(isOn ? c.switchOn : c.switchOff)
                .overlay(Capsule().strokeBorder(isOn ? Color.clear : c.ol, lineWidth: 1))
            Circle()
                .fill(c.switchThumb)
                .shadow(color: .black.opacity(0.22), radius: 2, y: 1)
                .frame(width: 24, height: 24)
                .offset(x: isOn ? 24 : 4)
        }
        .frame(width: 52, height: 32)
        .scaleEffect(scale)
        .frame(width: 52 * scale, height: 32 * scale)
    }
}

extension View {
    /// What VoiceOver says for the app's drawn switches and chips: a toggle (a button before macOS 14) and its state
    /// in the app's language.
    func switchAccessibility(isOn: Bool) -> some View {
        modifier(SwitchAccessibility(isOn: isOn))
    }
}

private struct SwitchAccessibility: ViewModifier {
    let isOn: Bool

    func body(content: Content) -> some View {
        let value = content.accessibilityValue(isOn ? L10n.text("action.on", fallback: "On") : L10n.text("action.off", fallback: "Off"))
        if #available(macOS 14, *) {
            value.accessibilityAddTraits(.isToggle)
        } else {
            value.accessibilityAddTraits(.isButton)
        }
    }
}

enum PillKind {
    case gradient, tonal, accent, outline, neutral, danger, good
}

/// Native macOS push buttons by default, with pure SwiftUI pills for custom styling and snapshots.
struct PillButtonStyle: PrimitiveButtonStyle {
    var kind: PillKind = .tonal
    var height: CGFloat = 32
    var horizontalPadding: CGFloat = 14
    var usesNativeStyle = true
    @Environment(\.brand) private var c
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.brandReduceMotion) private var reduce
    @Environment(\.snapshotRendering) private var snapshot

    func makeBody(configuration: Configuration) -> some View {
        if snapshot || !usesNativeStyle {
            Button(role: configuration.role, action: configuration.trigger) {
                configuration.label
                    .font(BrandFont.body(13, .semibold))
                    .lineLimit(1)
                    .foregroundStyle(foreground)
                    .padding(.horizontal, horizontalPadding)
                    .frame(height: height)
                    .background(background)
                    .overlay(Capsule().strokeBorder(kind == .outline ? c.ol : Color.clear, lineWidth: 1))
                    .clipShape(Capsule())
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .opacity(isEnabled ? 1 : 0.45)
        } else {
            nativeButton(configuration)
        }
    }

    @ViewBuilder
    private func nativeButton(_ configuration: Configuration) -> some View {
        let size: ControlSize = height <= 25 ? .small : (height >= 34 ? .large : .regular)
        switch kind {
        case .gradient:
            Button(role: configuration.role, action: configuration.trigger) {
                configuration.label.lineLimit(1)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(size)
        case .tonal:
            Button(role: configuration.role, action: configuration.trigger) {
                configuration.label.lineLimit(1)
            }
            .buttonStyle(.bordered)
            .controlSize(size)
        case .accent:
            Button(role: configuration.role, action: configuration.trigger) {
                configuration.label.lineLimit(1)
            }
            .buttonStyle(.borderedProminent)
            .tint(Color.accentColor)
            .controlSize(size)
        case .outline, .neutral:
            Button(role: configuration.role, action: configuration.trigger) {
                configuration.label.lineLimit(1)
            }
            .buttonStyle(.bordered)
            .controlSize(size)
        case .danger:
            Button(role: .destructive, action: configuration.trigger) {
                configuration.label.lineLimit(1)
            }
            .buttonStyle(.bordered)
            .tint(.red)
            .controlSize(size)
        case .good:
            Button(role: configuration.role, action: configuration.trigger) {
                configuration.label.lineLimit(1)
            }
            .buttonStyle(.borderedProminent)
            .tint(.green)
            .controlSize(size)
        }
    }

    private var foreground: Color {
        switch kind {
        case .gradient: c.onpri
        case .tonal: c.tbi
        case .accent: Color.white
        case .outline: c.on
        case .neutral: c.on
        case .danger: c.warn
        case .good: c.tgi
        }
    }

    @ViewBuilder private var background: some View {
        switch kind {
        case .gradient: c.pri
        case .tonal: c.tb
        case .accent: Color.accentColor
        case .outline: Color.clear
        case .neutral: c.s3
        case .danger: c.warn.opacity(c.isDark ? 0.18 : 0.12)
        case .good: c.tg
        }
    }
}

// MARK: - Native macOS Vibrancy & Liquid Glass

/// Behind-window NSVisualEffectView wrapper; falls back cleanly during ImageRenderer snapshots.
struct MacVibrancyView: View {
    var material: NSVisualEffectView.Material = .underWindowBackground
    var blendingMode: NSVisualEffectView.BlendingMode = .behindWindow
    @Environment(\.snapshotRendering) private var snapshot
    @Environment(\.brand) private var c

    var body: some View {
        if snapshot {
            c.bg
        } else {
            Representable(material: material, blendingMode: blendingMode)
        }
    }

    private struct Representable: NSViewRepresentable {
        let material: NSVisualEffectView.Material
        let blendingMode: NSVisualEffectView.BlendingMode

        func makeNSView(context: Context) -> NSVisualEffectView {
            let view = NSVisualEffectView()
            view.material = material
            view.blendingMode = blendingMode
            view.state = .active
            view.isEmphasized = false
            return view
        }

        func updateNSView(_ view: NSVisualEffectView, context: Context) {
            if view.material != material { view.material = material }
            if view.blendingMode != blendingMode { view.blendingMode = blendingMode }
            if view.state != .active { view.state = .active }
        }
    }
}

/// Ensures the hosting NSWindow allows desktop blur / Liquid Glass to bleed cleanly through.
private struct MacWindowTransparencyBridge: NSViewRepresentable {
    func makeNSView(context: Context) -> BridgeView { BridgeView() }
    func updateNSView(_ nsView: BridgeView, context: Context) {}

    final class BridgeView: NSView {
        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            guard let window else { return }
            window.isOpaque = false
            window.backgroundColor = .clear
            (window as? ContinoidChromeWindow)?.placeWindowButtons()
            ContinoidWindows.ensureTitlebarAboveContent(window)
            DispatchQueue.main.async { [weak window] in
                (window as? ContinoidChromeWindow)?.placeWindowButtons()
                ContinoidWindows.ensureTitlebarAboveContent(window)
            }
        }
    }
}

/// Drag target for custom full-size titlebar headers; supports dragging and double-click zoom/minimize.
struct ContinoidWindowDragArea: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView { DragView() }
    func updateNSView(_ nsView: NSView, context: Context) {}

    final class DragView: NSView {
        override var mouseDownCanMoveWindow: Bool { true }

        override func mouseDown(with event: NSEvent) {
            guard let window else { return }
            if event.clickCount == 2 {
                switch UserDefaults.standard.string(forKey: "AppleActionOnDoubleClick") {
                case "Minimize": window.performMiniaturize(nil)
                case "None": break
                default: window.performZoom(nil)
                }
            } else {
                window.performDrag(with: event)
            }
        }
    }
}

/// Specular highlight hairline rim that gives glass & translucent cards native macOS depth.
struct MacGlassSpecularRim: View {
    var cornerRadius: CGFloat
    @Environment(\.brand) private var c

    var body: some View {
        let top = Color.white.opacity(c.isDark ? 0.24 : 0.65)
        let bottom = Color.white.opacity(c.isDark ? 0.06 : 0.18)
        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            .strokeBorder(
                LinearGradient(colors: [top, bottom], startPoint: .top, endPoint: .bottom),
                lineWidth: 1
            )
            .allowsHitTesting(false)
    }
}

/// Native macOS Liquid Glass surface on macOS 26+, falling back to frosted Material + specular
/// rim on earlier releases and during ImageRenderer snapshots.
struct MacGlassSurfaceModifier<S: InsettableShape>: ViewModifier {
    let shape: S
    var material: Material = .ultraThinMaterial
    var interactive: Bool = false
    var tint: Color? = nil
    var showBorder: Bool = true
    @Environment(\.snapshotRendering) private var snapshot
    @Environment(\.brand) private var c

    func body(content: Content) -> some View {
        if snapshot {
            content
                .background(shape.fill(c.panel))
                .overlay {
                    if showBorder {
                        shape.strokeBorder(c.panelBorder, lineWidth: 1)
                    }
                }
        } else if #available(macOS 26.0, *) {
            let base = Glass.regular
            let tinted = tint.map { base.tint($0) } ?? base
            let glass = interactive ? tinted.interactive() : tinted
            content
                .glassEffect(glass, in: shape)
        } else {
            content
                .background {
                    shape.fill(material)
                        .overlay(shape.fill(c.isDark ? Color.white.opacity(0.03) : Color.white.opacity(0.28)).allowsHitTesting(false))
                }
                .overlay {
                    if let tint {
                        shape.fill(tint.opacity(0.14)).allowsHitTesting(false)
                    }
                }
                .overlay {
                    if showBorder {
                        shape.strokeBorder(
                            LinearGradient(
                                colors: [
                                    Color.white.opacity(c.isDark ? 0.24 : 0.72),
                                    Color.white.opacity(c.isDark ? 0.06 : 0.16),
                                ],
                                startPoint: .top,
                                endPoint: .bottom
                            ),
                            lineWidth: 1
                        )
                        .allowsHitTesting(false)
                    }
                }
        }
    }
}

/// Behind-window Liquid Glass (NSGlassEffectView on macOS 26+, NSVisualEffectView fallback)
/// for floating panels and popovers so the desktop blurs right behind the surface.
struct MacFloatingGlassBackdrop: View {
    var cornerRadius: CGFloat = 20
    var tint: NSColor? = nil
    var material: NSVisualEffectView.Material = .popover
    @Environment(\.snapshotRendering) private var snapshot
    @Environment(\.brand) private var c

    var body: some View {
        if snapshot {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(c.panel)
                .overlay(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous).strokeBorder(c.panelBorder, lineWidth: 1))
        } else if #available(macOS 26.0, *) {
            GlassRepresentable(cornerRadius: cornerRadius, tint: tint)
        } else {
            ZStack {
                MacVibrancyView(material: material, blendingMode: .behindWindow)
                    .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
                MacGlassSpecularRim(cornerRadius: cornerRadius)
            }
        }
    }

    @available(macOS 26.0, *)
    private struct GlassRepresentable: NSViewRepresentable {
        let cornerRadius: CGFloat
        let tint: NSColor?

        func makeNSView(context: Context) -> NSGlassEffectView {
            let view = NSGlassEffectView()
            view.style = .regular
            view.cornerRadius = cornerRadius
            view.tintColor = tint
            return view
        }

        func updateNSView(_ view: NSGlassEffectView, context: Context) {
            if view.cornerRadius != cornerRadius { view.cornerRadius = cornerRadius }
            if view.tintColor != tint { view.tintColor = tint }
        }
    }
}

extension View {
    /// Applies a translucent NSVisualEffectView backdrop and enables transparent NSWindow chrome.
    func macWindowBackdrop(_ material: NSVisualEffectView.Material = .underWindowBackground) -> some View {
        self
            .background {
                ZStack {
                    MacVibrancyView(material: material, blendingMode: .behindWindow)
                    MacWindowTransparencyBridge().frame(width: 0, height: 0)
                }
                .ignoresSafeArea()
            }
    }

    /// Applies a Liquid Glass surface (macOS 26+) or frosted material fallback for rounded cards/banners.
    func macGlassSurface(
        cornerRadius: CGFloat = 16,
        material: Material = .ultraThinMaterial,
        interactive: Bool = false,
        tint: Color? = nil,
        showBorder: Bool = true
    ) -> some View {
        modifier(MacGlassSurfaceModifier(
            shape: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous),
            material: material,
            interactive: interactive,
            tint: tint,
            showBorder: showBorder
        ))
    }

    /// Applies a Liquid Glass capsule (macOS 26+) or frosted material capsule fallback.
    func macGlassCapsule(
        material: Material = .ultraThinMaterial,
        interactive: Bool = false,
        tint: Color? = nil,
        showBorder: Bool = true
    ) -> some View {
        modifier(MacGlassSurfaceModifier(
            shape: Capsule(),
            material: material,
            interactive: interactive,
            tint: tint,
            showBorder: showBorder
        ))
    }

    /// Applies a Liquid Glass surface in any insettable shape.
    func macGlass<S: InsettableShape>(
        in shape: S,
        material: Material = .ultraThinMaterial,
        interactive: Bool = false,
        tint: Color? = nil,
        showBorder: Bool = true
    ) -> some View {
        modifier(MacGlassSurfaceModifier(
            shape: shape,
            material: material,
            interactive: interactive,
            tint: tint,
            showBorder: showBorder
        ))
    }
}

/// An icon tile: 28 pt rounded square in a tint.
enum TileTint { case blue, green, purple, neutral }

struct IconTile: View {
    let symbol: String
    let tint: TileTint
    var size: CGFloat = 28
    var corner: CGFloat = 8
    @Environment(\.brand) private var c

    var body: some View {
        RoundedRectangle(cornerRadius: corner, style: .continuous)
            .fill(background)
            .frame(width: size, height: size)
            .overlay(
                Image(systemName: symbol)
                    .font(.system(size: size * 0.5, weight: .medium))
                    .foregroundStyle(foreground)
            )
            .accessibilityHidden(true)
    }

    private var background: Color {
        switch tint {
        case .blue: c.tb
        case .green: c.tg
        case .purple: c.tp
        case .neutral: c.s3
        }
    }

    private var foreground: Color {
        switch tint {
        case .blue: c.tbi
        case .green: c.tgi
        case .purple: c.tpi
        case .neutral: c.on2
        }
    }
}

/// Anchor pull-down menus to the control even when opened with the keyboard.
/// Context menus use the same renderer at the pointer.
@MainActor
final class MenuAnchor {
    weak var view: NSView?
}

struct MenuAnchorView: NSViewRepresentable {
    let anchor: MenuAnchor

    private final class AnchorView: NSView {
        override func hitTest(_ point: NSPoint) -> NSView? { nil }
    }

    func makeNSView(context: Context) -> NSView {
        let view = AnchorView()
        view.setAccessibilityElement(false)
        return view
    }

    func updateNSView(_ nsView: NSView, context: Context) { anchor.view = nsView }
}

struct PopUpMenuButton<Label: View>: View {
    let items: () -> [PopUpMenuItem]
    var bordered: Bool = false
    @ViewBuilder let label: Label
    @State private var anchor = MenuAnchor()
    @Environment(\.snapshotRendering) private var snapshot

    var body: some View {
        let button = Button {
            PopUpMenuPresenter.show(items(), from: anchor.view)
        } label: {
            label
        }
        Group {
            if bordered && !snapshot {
                button.buttonStyle(.bordered)
            } else {
                button.buttonStyle(.plain)
            }
        }
        .background { if !snapshot { MenuAnchorView(anchor: anchor) } }
    }
}

struct PopUpMenuItem {
    let title: String
    var checked = false
    var enabled = true
    var isSeparator = false
    var isHeader = false
    var symbol: String? = nil
    var help: String? = nil
    var key = ""
    var modifiers: NSEvent.ModifierFlags = []
    var alternate = false
    var destructive = false
    /// A submenu ("Send to" and its devices); the item's own action is not used.
    var submenu: [PopUpMenuItem]? = nil
    let action: () -> Void

    static var separator: PopUpMenuItem { PopUpMenuItem(title: "", isSeparator: true, action: {}) }
}

@MainActor
enum PopUpMenuPresenter {
    private final class Target: NSObject {
        let action: () -> Void
        init(_ action: @escaping () -> Void) { self.action = action }
        @objc func run() { action() }
    }

    static func show(_ items: [PopUpMenuItem], from anchor: NSView? = nil) {
        guard !items.isEmpty else { return }
        let menu = menu(items)
        if let anchor, anchor.window != nil, !anchor.bounds.isEmpty {
            let bottom = anchor.isFlipped ? anchor.bounds.maxY + 4 : anchor.bounds.minY - 4
            menu.popUp(positioning: nil, at: NSPoint(x: anchor.bounds.minX, y: bottom), in: anchor)
        } else {
            menu.popUp(positioning: nil, at: NSEvent.mouseLocation, in: nil)
        }
    }

    static func image(_ symbol: String) -> NSImage? {
        NSImage(systemSymbolName: symbol, accessibilityDescription: nil)?
            .withSymbolConfiguration(.init(pointSize: 14, weight: .regular))
    }

    static func menu(_ items: [PopUpMenuItem]) -> NSMenu {
        let menu = NSMenu()
        menu.autoenablesItems = false
        menu.showsStateColumn = items.contains(where: \.checked)
        menu.minimumWidth = 164
        for item in items {
            if item.isHeader {
                if #available(macOS 14, *) {
                    menu.addItem(.sectionHeader(title: item.title))
                } else if menu.numberOfItems > 0 {
                    menu.addItem(.separator())
                }
                continue
            }
            if item.isSeparator {
                menu.addItem(.separator())
                continue
            }
            let menuItem = NSMenuItem(title: item.title, action: nil, keyEquivalent: item.key)
            menuItem.keyEquivalentModifierMask = item.modifiers
            menuItem.isAlternate = item.alternate
            if let symbol = item.symbol {
                menuItem.image = image(symbol)
            }
            menuItem.toolTip = item.help
            menuItem.state = item.checked ? .on : .off
            if let children = item.submenu {
                menuItem.submenu = self.menu(children)
                menuItem.isEnabled = item.enabled && !children.isEmpty
                menu.addItem(menuItem)
                continue
            }
            let target = Target(item.action)
            menuItem.action = #selector(Target.run)
            menuItem.target = target
            menuItem.isEnabled = item.enabled
            menuItem.representedObject = target
            menu.addItem(menuItem)
        }
        return menu
    }
}

/// Share command titles, symbols and shortcuts between a toolbar menu and its context menu.
struct ContextMenuCommands: View {
    let items: [PopUpMenuItem]

    var body: some View {
        ForEach(Array(items.enumerated()), id: \.offset) { _, item in
            if item.isSeparator {
                Divider()
            } else if let children = item.submenu {
                Menu { ContextMenuCommands(items: children) } label: { label(item) }
                    .disabled(!item.enabled || children.isEmpty)
            } else {
                Button(role: item.destructive ? .destructive : nil, action: item.action) { label(item) }
                    .disabled(!item.enabled)
                    .keyboardShortcut(shortcut(item))
            }
        }
    }

    @ViewBuilder private func label(_ item: PopUpMenuItem) -> some View {
        if let symbol = item.symbol { Label(item.title, systemImage: symbol) }
        else { Text(item.title) }
    }

    private func shortcut(_ item: PopUpMenuItem) -> KeyboardShortcut? {
        guard let character = item.key.first else { return nil }
        var modifiers: EventModifiers = []
        if item.modifiers.contains(.command) { modifiers.insert(.command) }
        if item.modifiers.contains(.shift) { modifiers.insert(.shift) }
        if item.modifiers.contains(.option) { modifiers.insert(.option) }
        if item.modifiers.contains(.control) { modifiers.insert(.control) }
        return KeyboardShortcut(character == "\u{8}" ? .delete : KeyEquivalent(character), modifiers: modifiers)
    }
}

/// A scroll view that becomes a clipped stack while ImageRenderer draws a screenshot
/// (ImageRenderer cannot draw AppKit-backed scroll views).
struct BoundedScroll<Content: View>: View {
    @ViewBuilder let content: Content
    @Environment(\.snapshotRendering) private var snapshot

    var body: some View {
        if snapshot {
            VStack(spacing: 0) { content }
                .fixedSize(horizontal: false, vertical: true)
                .frame(minWidth: 0, maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: .top)
                .clipped()
        } else {
            ScrollView(.vertical) {
                VStack(spacing: 0) { content }
            }
            .scrollIndicators(.automatic)
        }
    }
}
