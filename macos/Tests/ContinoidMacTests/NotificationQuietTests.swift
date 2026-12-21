import Foundation
import XCTest
@testable import ContinoidMac

/// Notifications > Mute phone notifications: a timed or open-ended quiet period kept on this Mac.
@MainActor
final class NotificationQuietTests: XCTestCase {
    private var suiteName = ""
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        suiteName = "NotificationQuietTests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suiteName)
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suiteName)
        super.tearDown()
    }

    func testAnHourPassesAndClearsItself() {
        var now = Date(timeIntervalSince1970: 1_800_000_000)
        let quiet = NotificationQuiet(defaults: defaults, clock: { now })
        XCTAssertFalse(quiet.isQuiet())
        quiet.mute(.oneHour)
        XCTAssertTrue(quiet.isQuiet())
        XCTAssertEqual(quiet.duration(), .oneHour)

        now = now.addingTimeInterval(3599)
        XCTAssertTrue(quiet.isQuiet())
        now = now.addingTimeInterval(2)
        XCTAssertFalse(quiet.isQuiet(), "a time that ran out is not quiet")
        XCTAssertNil(quiet.until, "the expired time is forgotten")
        XCTAssertEqual(quiet.duration(), .off)
    }

    func testIndefiniteLastsUntilTurnedBackOn() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let quiet = NotificationQuiet(defaults: defaults, clock: { now })
        quiet.mute(.indefinite)
        XCTAssertTrue(quiet.isQuiet())
        XCTAssertEqual(quiet.duration(), .indefinite)
        XCTAssertEqual(quiet.summary(now), L10n.text("quiet.summary.indefinite",
                                                     fallback: "Device notifications are not shown on this Mac until you turn them back on."))
        quiet.unmute()
        XCTAssertFalse(quiet.isQuiet())
        XCTAssertNil(quiet.summary(now))
        XCTAssertEqual(quiet.duration(), .off)
    }

    func testTheChoiceSurvivesARelaunchAndAPastTimeDoesNot() {
        var now = Date(timeIntervalSince1970: 1_800_000_000)
        NotificationQuiet(defaults: defaults, clock: { now }).mute(.twentyFourHours)
        let reopened = NotificationQuiet(defaults: defaults, clock: { now })
        XCTAssertTrue(reopened.isQuiet())
        XCTAssertEqual(reopened.duration(), .twentyFourHours)
        now = now.addingTimeInterval(25 * 3600)
        XCTAssertFalse(reopened.isQuiet(), "nothing is replayed after Continoid was closed")
    }

    func testTheSummaryNamesTheEndOfATimedQuietPeriod() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let quiet = NotificationQuiet(defaults: defaults, clock: { now })
        quiet.mute(.twentyFourHours)
        let summary = quiet.summary(now)
        let stamp = DateFormatter.localizedString(from: now.addingTimeInterval(24 * 3600), dateStyle: .medium, timeStyle: .short)
        XCTAssertEqual(summary, String(format: L10n.text("quiet.summary.until",
                                                         fallback: "Device notifications are not shown on this Mac until %@. Calls still ring."), stamp))
    }

    func testChoosingOffClearsBothKinds() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let quiet = NotificationQuiet(defaults: defaults, clock: { now })
        quiet.mute(.indefinite)
        XCTAssertTrue(quiet.isIndefinite)
        quiet.mute(.off)
        XCTAssertFalse(quiet.isIndefinite)
        XCTAssertNil(quiet.until)
        XCTAssertFalse(quiet.isQuiet())
    }

    func testMuteOneAppExpiresAndCanBeClearedIndependently() {
        var now = Date(timeIntervalSince1970: 1_800_000_000)
        let quiet = NotificationQuiet(defaults: defaults, clock: { now })
        quiet.muteApp("app.chat", name: "Chat", for: .oneHour)
        quiet.muteApp("app.mail", name: "Mail", for: .indefinite)
        XCTAssertFalse(quiet.isQuiet())
        XCTAssertTrue(quiet.isAppMuted("app.chat"))
        XCTAssertFalse(quiet.isAppMuted("app.calendar"))

        now += 3601
        let reopened = NotificationQuiet(defaults: defaults, clock: { now })
        XCTAssertEqual(reopened.mutedApplications.map(\.id), ["app.mail"])
        reopened.muteApp("app.mail", name: "Mail", for: .off)
        XCTAssertTrue(reopened.mutedApplications.isEmpty)
    }

}
