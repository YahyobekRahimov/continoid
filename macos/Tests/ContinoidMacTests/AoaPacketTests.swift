import Foundation
import XCTest
@testable import ContinoidMac

final class AoaPacketTests: XCTestCase {
    func testFixedRecordsCarryAllBytes() throws {
        for length in [1, 511, 512, 1024, AoaPacket.maximumPayload] {
            let data = Data((0..<length).map { UInt8(truncatingIfNeeded: $0) })
            let packet = try XCTUnwrap(AoaPacket.encode(data))
            XCTAssertEqual(packet.count, AoaPacket.bytes)
            XCTAssertEqual(AoaPacket.decode(packet), data)
        }
    }

    func testIncompleteAndEndRecordsDoNotDeliverBytes() {
        XCTAssertNil(AoaPacket.decode(Data(count: 3)))
        XCTAssertNil(AoaPacket.decode(AoaPacket.end))
        XCTAssertNil(AoaPacket.decode(Data(repeating: 255, count: AoaPacket.bytes)))
    }
}
