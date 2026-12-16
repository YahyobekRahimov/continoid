import Foundation
import XCTest
@testable import ContinoidMac

/// Privacy > Unlock to reveal: the rules, without a prompt. The class itself is checked through its stored choice and
/// its clock, the parts a test can drive.
final class RevealAuthTests: XCTestCase {
    private let now = Date(timeIntervalSince1970: 1_800_000_000)

    func testNeverNeverAsks() {
        XCTAssertFalse(revealAuthRequired(.never, needsAuth: true, lastSuccess: nil, now: now))
    }

    func testAfterWakeAsksOnlyAfterAWakeOrLock() {
        XCTAssertFalse(revealAuthRequired(.afterWake, needsAuth: false, lastSuccess: nil, now: now))
        XCTAssertTrue(revealAuthRequired(.afterWake, needsAuth: true, lastSuccess: nil, now: now))
        // One action that opens two windows after a wake asks once: the grace covers the second window.
        XCTAssertFalse(revealAuthRequired(.afterWake, needsAuth: true, lastSuccess: now.addingTimeInterval(-2), now: now))
    }

    func testEveryTimeAsksAndItsGraceCoversTheSameAction() {
        XCTAssertTrue(revealAuthRequired(.always, needsAuth: false, lastSuccess: nil, now: now))
        // One action that opens two windows asks once: a prompt two seconds ago still covers this window.
        XCTAssertFalse(revealAuthRequired(.always, needsAuth: false,
                                          lastSuccess: now.addingTimeInterval(-(revealAuthGrace - 2)), now: now))
        XCTAssertTrue(revealAuthRequired(.always, needsAuth: false,
                                         lastSuccess: now.addingTimeInterval(-(revealAuthGrace + 1)), now: now))
    }

    func testAnUnknownStoredChoiceReadsAsNever() {
        XCTAssertEqual(RevealAuthPolicy.stored(nil), .never)
        XCTAssertEqual(RevealAuthPolicy.stored("sometimes"), .never)
        XCTAssertEqual(RevealAuthPolicy.stored("always"), .always)
        XCTAssertEqual(RevealAuthPolicy.stored("afterWake"), .afterWake)
    }

    @MainActor
    func testTheStoredPolicySurvivesAndDefaultsToNever() throws {
        let suite = try XCTUnwrap(UserDefaults(suiteName: "RevealAuthTests.\(UUID().uuidString)"))
        defer { suite.removePersistentDomain(forName: "RevealAuthTests") }
        let auth = RevealAuth(defaults: suite, workspace: .shared, distributed: .default)
        XCTAssertEqual(auth.policy, .never)
        auth.policy = .always
        XCTAssertEqual(RevealAuth(defaults: suite, workspace: .shared, distributed: .default).policy, .always)
    }
}
