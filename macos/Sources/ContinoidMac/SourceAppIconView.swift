import AppKit
import SwiftUI

/// Renders the Android source app's real icon (Gmail, Phone, Messages, WhatsApp, etc.) without
/// falling back to Continoid's own app icon.
struct SourceAppIconView: View {
    let iconData: Data?
    let packageName: String
    let applicationName: String
    var isCall: Bool = false
    var isEmail: Bool = false
    var size: CGFloat = 38

    var body: some View {
        Group {
            if let image = decodedImage {
                Image(nsImage: image)
                    .resizable()
                    .interpolation(.high)
                    .aspectRatio(contentMode: .fill)
                    .frame(width: size, height: size)
                    .clipShape(RoundedRectangle(cornerRadius: size * 0.23, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: size * 0.23, style: .continuous)
                            .strokeBorder(.white.opacity(0.14), lineWidth: 0.5)
                    )
            } else {
                let fallback = fallbackStyle
                ZStack {
                    RoundedRectangle(cornerRadius: size * 0.23, style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: [fallback.top, fallback.bottom],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                    Image(systemName: fallback.symbol)
                        .font(.system(size: size * 0.46, weight: .semibold))
                        .foregroundStyle(.white)
                }
                .frame(width: size, height: size)
                .overlay(
                    RoundedRectangle(cornerRadius: size * 0.23, style: .continuous)
                        .strokeBorder(.white.opacity(0.18), lineWidth: 0.5)
                )
            }
        }
        .accessibilityHidden(true)
    }

    private var decodedImage: NSImage? {
        guard let iconData, !iconData.isEmpty else { return nil }
        return SourceAppIconCache.image(for: iconData)
    }

    var fallbackSymbolName: String { fallbackStyle.symbol }

    private var fallbackStyle: (symbol: String, top: Color, bottom: Color) {
        let pkg = packageName.lowercased()
        let app = applicationName.lowercased()
        if isCall || pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("incallui") || app == "phone" {
            return ("phone.fill", Color(hex: 0x34C759), Color(hex: 0x248A3D))
        }
        if isEmail || pkg.contains("gm") || pkg.contains("mail") || pkg.contains("outlook") || app.contains("mail") {
            return ("envelope.fill", Color(hex: 0x3B9EFF), Color(hex: 0x0066CC))
        }
        if pkg.contains("whatsapp") {
            return ("phone.bubble.left.fill", Color(hex: 0x34C759), Color(hex: 0x1F8E3D))
        }
        if pkg.contains("mms") || pkg.contains("messaging") || pkg.contains("sms") || app.contains("message") {
            return ("message.fill", Color(hex: 0x34C759), Color(hex: 0x248A3D))
        }
        return ("bell.fill", Color(hex: 0x47BFFF), Color(hex: 0x0A84FF))
    }
}

enum SourceAppIconCache {
    @MainActor private static var cache: [Int: NSImage] = [:]

    @MainActor
    static func image(for data: Data) -> NSImage? {
        let key = data.hashValue
        if let cached = cache[key] { return cached }
        guard let img = NSImage(data: data), img.size.width > 0, img.size.height > 0 else { return nil }
        if cache.count > 64 { cache.removeAll(keepingCapacity: true) }
        cache[key] = img
        return img
    }
}
