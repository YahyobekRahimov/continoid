import Foundation
import ImageIO
import UniformTypeIdentifiers

/// Inspect the image header before handing small thumbnail bytes to AppKit.
func boundedPhoneJPEG(_ raw: Any?, maximumBase64: Int, edge: Int) -> Data? {
    let options = [kCGImageSourceShouldCache: false] as CFDictionary
    guard let encoded = raw as? String, encoded.utf8.count <= maximumBase64,
          let data = Data(base64Encoded: encoded),
          let source = CGImageSourceCreateWithData(data as CFData, options),
          CGImageSourceGetType(source) as String? == UTType.jpeg.identifier,
          let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, options) as? [CFString: Any],
          let width = properties[kCGImagePropertyPixelWidth] as? Int, (1...edge).contains(width),
          let height = properties[kCGImagePropertyPixelHeight] as? Int, (1...edge).contains(height) else { return nil }
    return data
}
