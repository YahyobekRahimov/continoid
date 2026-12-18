import AppKit
import CoreImage.CIFilterBuiltins

enum QRCodeImage {
    private static let context = CIContext(options: [.useSoftwareRenderer: true])

    static func make(for url: URL) -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(url.absoluteString.utf8)
        guard let pattern = filter.outputImage else { return nil }
        // Keep four white modules around the code so it scans on dark backgrounds too.
        let canvas = pattern.extent.insetBy(dx: -4, dy: -4)
        let white = CIImage(color: CIColor.white).cropped(to: canvas)
        let output = pattern.composited(over: white).transformed(by: CGAffineTransform(scaleX: 5, y: 5))
        guard let image = context.createCGImage(output, from: output.extent) else { return nil }
        return NSImage(cgImage: image, size: output.extent.size)
    }
}
