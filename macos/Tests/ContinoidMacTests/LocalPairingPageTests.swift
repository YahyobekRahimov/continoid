import Foundation
import XCTest
@testable import ContinoidMac

@MainActor
final class LocalPairingPageTests: XCTestCase {
    func testPairingPageServesOnlyTheExpiringURL() async throws {
        let device = "7a4d8a7f-caf8-4c77-b1b3-ae37e4ef862f"
        let server = LocalPairingPage(host: "127.0.0.1", deviceID: device)
        server.start()
        defer { server.stop() }

        for _ in 0..<60 {
            if server.url != nil || server.failed { break }
            try await Task.sleep(for: .milliseconds(25))
        }
        let url = try XCTUnwrap(server.url)
        let (data, reply) = try await URLSession.shared.data(from: url)
        XCTAssertEqual((reply as? HTTPURLResponse)?.statusCode, 200)
        XCTAssertEqual((reply as? HTTPURLResponse)?.value(forHTTPHeaderField: "Cache-Control"), "no-store")
        XCTAssertTrue(String(decoding: data, as: UTF8.self).contains("device=\(device)"))
        XCTAssertTrue(String(decoding: data, as: UTF8.self).contains("continoid://lan-pair?"))
        let (_, badReply) = try await URLSession.shared.data(from: url.deletingLastPathComponent().appendingPathComponent("bad-token"))
        XCTAssertEqual((badReply as? HTTPURLResponse)?.statusCode, 404)
    }
}
