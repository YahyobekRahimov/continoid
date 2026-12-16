import XCTest
@testable import ContinoidMac

/// The glance's snapshot requests: one at a time per phone, with a change that arrives meanwhile
/// fetched as soon as the phone answers instead of at the next poll.
final class PhoneSnapshotRequestTests: XCTestCase {
    func testAChangeDuringARequestIsFetchedWhenTheAnswerLands() {
        var queue = PhoneNotificationsRequestQueue()
        let poll = UUID()
        XCTAssertEqual(queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: poll)?.id, poll)
        XCTAssertFalse(queue.refreshPending)

        // A notification was posted while the poll was answered: remembered, not dropped.
        XCTAssertNil(queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: UUID()))
        XCTAssertTrue(queue.refreshPending)

        XCTAssertTrue(queue.finish(poll), "the answer lands and the new notification is fetched at once")
        XCTAssertNil(queue.inFlight)
        XCTAssertFalse(queue.refreshPending, "one refresh, not one per change")
    }

    func testSeveralChangesCoalesceIntoOneRefresh() {
        var queue = PhoneNotificationsRequestQueue()
        let poll = UUID()
        _ = queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: poll)
        XCTAssertNil(queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: UUID()))
        XCTAssertNil(queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: UUID()))

        XCTAssertTrue(queue.finish(poll))
        XCTAssertFalse(queue.finish(poll), "a second answer for the same request fetches nothing")
        XCTAssertFalse(queue.refreshPending)
    }

    func testAnAnswerForAnOlderRequestChangesNothing() {
        var queue = PhoneNotificationsRequestQueue()
        let first = UUID()
        let second = UUID()
        _ = queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: first)
        queue.clear()
        _ = queue.begin(deviceID: "phone", quietly: false, sessionID: "session", id: second)

        XCTAssertFalse(queue.finish(first), "a late answer never clears the request in flight")
        XCTAssertEqual(queue.inFlight?.id, second)
    }

    func testAnotherPhoneOrAPersonAskedRequestStartsAtOnce() {
        var queue = PhoneNotificationsRequestQueue()
        XCTAssertNotNil(queue.begin(deviceID: "phone-a", quietly: true, sessionID: "session", id: UUID()))
        XCTAssertNotNil(queue.begin(deviceID: "phone-b", quietly: true, sessionID: "session", id: UUID()),
                        "the other phone is not answering anything")
        XCTAssertEqual(queue.target, "phone-b")

        // Refresh in the window is not quiet, so it replaces whatever the glance had outstanding.
        XCTAssertNotNil(queue.begin(deviceID: "phone-b", quietly: false, sessionID: "session", id: UUID()))
        XCTAssertFalse(queue.quiet)
    }

    func testClearDropsTheQueuedRefresh() {
        var queue = PhoneNotificationsRequestQueue()
        let poll = UUID()
        _ = queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: poll)
        _ = queue.begin(deviceID: "phone", quietly: true, sessionID: "session", id: UUID())

        // The panel closed: the queued change must not reopen anything.
        queue.clear()
        XCTAssertNil(queue.target)
        XCTAssertNil(queue.inFlight)
        XCTAssertFalse(queue.refreshPending)
        XCTAssertFalse(queue.finish(poll))
    }
}
