import AppKit
import XCTest
@testable import ContinoidMac

@MainActor
final class ClipboardHistoryTests: XCTestCase {
    private var defaults: UserDefaults!
    private var suite: String!
    private var fileURL: URL!

    override func setUp() {
        super.setUp()
        suite = "ClipboardHistoryTests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
        fileURL = FileManager.default.temporaryDirectory.appendingPathComponent("clipboard-history-\(UUID().uuidString).json")
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suite)
        try? FileManager.default.removeItem(at: fileURL)
        super.tearDown()
    }

    private func makeHistory(enabled: Bool = true) -> ClipboardHistory {
        defaults.set(enabled, forKey: ClipboardHistory.defaultsKey)
        return ClipboardHistory(fileURL: fileURL, defaults: defaults, pasteboard: NSPasteboard(name: NSPasteboard.Name("clipboard-history-tests-\(UUID().uuidString)")))
    }

    func testPruneKeepsNewestWithinSevenDaysAndCap() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        var items = (0..<250).map { index in
            ClipboardHistoryItem(text: "clip \(index)", date: now.addingTimeInterval(TimeInterval(-index)))
        }
        items.append(ClipboardHistoryItem(text: "old", date: now.addingTimeInterval(-8 * 24 * 3600)))
        let pruned = ClipboardHistoryRules.pruned(items, now: now)
        XCTAssertEqual(pruned.count, ClipboardHistoryRules.maximumItems)
        XCTAssertEqual(pruned.first?.text, "clip 0")
        XCTAssertFalse(pruned.contains { $0.text == "old" })
        XCTAssertEqual(pruned.map(\.date), pruned.map(\.date).sorted(by: >))
    }

    func testSearchIgnoresCaseAndDiacritics() {
        let item = ClipboardHistoryItem(text: "Café résumé")
        XCTAssertTrue(ClipboardHistoryRules.matches(item, query: "cafe"))
        XCTAssertTrue(ClipboardHistoryRules.matches(item, query: "RÉSUMÉ"))
        XCTAssertTrue(ClipboardHistoryRules.matches(item, query: "  "))
        XCTAssertFalse(ClipboardHistoryRules.matches(item, query: "tea"))
    }

    func testPreviewFlattensWhitespaceAndCutsLongText() {
        XCTAssertEqual(ClipboardHistoryRules.preview("one\n\n two\tthree"), "one two three")
        let long = String(repeating: "a", count: 300)
        XCTAssertEqual(ClipboardHistoryRules.preview(long).count, 141)
        XCTAssertTrue(ClipboardHistoryRules.preview(long).hasSuffix("\u{2026}"))
    }

    func testBoundedCutsWithoutSplittingScalars() {
        let text = String(repeating: "é", count: ClipboardHistoryRules.maximumTextBytes)
        let bounded = ClipboardHistoryRules.bounded(text)
        XCTAssertLessThanOrEqual(bounded.utf8.count, ClipboardHistoryRules.maximumTextBytes)
        XCTAssertFalse(bounded.isEmpty)
    }

    func testDisabledHistoryStoresNothing() {
        let history = makeHistory(enabled: false)
        history.record(text: "secret")
        XCTAssertTrue(history.items.isEmpty)
        history.setEnabled(true)
        history.record(text: "kept")
        XCTAssertEqual(history.items.map(\.text), ["kept"])
        history.setEnabled(false)
        XCTAssertTrue(history.items.isEmpty)
    }

    func testDecliningDisablePreservesSavedClips() {
        let history = makeHistory()
        history.record(text: "keep this")
        var confirmations = 0
        history.requestEnabled(false) { confirmations += 1; return false }
        XCTAssertTrue(history.enabled)
        XCTAssertEqual(history.items.map(\.text), ["keep this"])
        history.requestEnabled(false) { confirmations += 1; return true }
        XCTAssertFalse(history.enabled)
        XCTAssertTrue(history.items.isEmpty)
        XCTAssertEqual(confirmations, 2)
    }

    func testRecordDeduplicatesAndMovesToTop() {
        let history = makeHistory()
        let now = Date()
        history.record(text: "one", at: now)
        history.record(text: "two", at: now.addingTimeInterval(10))
        history.record(text: "one", at: now.addingTimeInterval(20))
        XCTAssertEqual(history.items.map(\.text), ["one", "two"])
        history.record(text: "one", at: now.addingTimeInterval(21))
        XCTAssertEqual(history.items.map(\.text), ["one", "two"])
    }

    func testHistorySurvivesRelaunchAndPhoneSourceIsKept() throws {
        let history = makeHistory()
        history.record(text: "from phone", source: "OnePlus 11", at: Date())
        let reloaded = ClipboardHistory(fileURL: fileURL, defaults: defaults, pasteboard: NSPasteboard(name: NSPasteboard.Name("other-\(UUID().uuidString)")))
        XCTAssertEqual(reloaded.items.map(\.text), ["from phone"])
        XCTAssertEqual(reloaded.items.first?.source, "OnePlus 11")
        let attributes = try FileManager.default.attributesOfItem(atPath: fileURL.path)
        XCTAssertEqual((attributes[.posixPermissions] as? NSNumber)?.intValue, 0o600)
    }

    func testNoteOwnWritePreventsRecordingItsOwnPasteboardWrite() {
        let pasteboard = NSPasteboard(name: NSPasteboard.Name("clipboard-history-tests-\(UUID().uuidString)"))
        defaults.set(true, forKey: ClipboardHistory.defaultsKey)
        let history = ClipboardHistory(fileURL: fileURL, defaults: defaults, pasteboard: pasteboard)
        history.start()
        let item = ClipboardHistoryItem(text: "put back")
        history.copyToPasteboard(item)
        XCTAssertEqual(pasteboard.string(forType: .string), "put back")
        XCTAssertTrue(history.items.isEmpty)
    }
}
