import AppKit
import Foundation

/// Continoid identifiers for Keychain items, support folders, and test instances.
enum Edition {
    /// A debug test instance (TestInstance) takes its own bundle ID, so its support folder, Keychain items and
    /// preferences never touch the Continoid installed on the same Mac.
    static let identifier = TestInstance.enabled ? (Bundle.main.bundleIdentifier ?? "com.continoid.app") : "com.continoid.app"
    static let displayName = "Continoid"
    static let trustKeychainService = "\(identifier).trust"
    static let identityKeychainService = "\(identifier).identity"
    /// Folder name under Application Support and Caches.
    static let supportFolderName = identifier
    /// In-app Help (About > Help): the guides in Continoid's repository.
    static let userGuideURL = URL(string: "https://github.com/continoid/continoid/blob/main/docs/user-guide.md")!
    static let troubleshootingURL = URL(string: "https://github.com/continoid/continoid/blob/main/docs/user-guide.md#troubleshooting")!
}

/// A throwaway second Continoid on a Mac that already runs one, for live tests (Connect anywhere over the public
/// relay). Debug builds only, and only when Info.plist has `ContinoidTestInstance` = true: release builds compile
/// this to `enabled = false`, so none of it can switch on in a shipped app. It takes its own bundle ID (support
/// folder, Keychain, preferences), its own TCP port (`ContinoidTestPort`), and reads commands from files in
/// `/tmp/<bundle id>-control/` (TestControl in Pairing.swift).
enum TestInstance {
    #if DEBUG
    static let enabled = Bundle.main.object(forInfoDictionaryKey: "ContinoidTestInstance") as? Bool == true
    #else
    static let enabled = false
    #endif

    /// The listening port; nil keeps 42458.
    static let port: UInt16? = enabled ? (Bundle.main.object(forInfoDictionaryKey: "ContinoidTestPort") as? NSNumber)?.uint16Value : nil
    static var listeningPort: UInt16 { port ?? 42_458 }
    /// Its own Bonjour type (`ContinoidTestServiceType`, such as `_continoidst._tcp.`), so no real Continoid on the network
    /// lists it and it lists none of them; nil keeps `_continoid._tcp.`.
    static let serviceType: String? = enabled ? (Bundle.main.object(forInfoDictionaryKey: "ContinoidTestServiceType") as? String).flatMap { $0.hasPrefix("_") ? $0 : nil } : nil
}

/// The pasteboard Continoid's clipboard features read and write: the system clipboard, except in a debug test instance,
/// which gets a private named pasteboard of its own. A test instance on a Mac that runs the real Continoid would
/// otherwise put test clips on the person's clipboard, and the real app's automatic clipboard would send them on to
/// their devices (docs/acceptance-1.0.md).
enum AppPasteboard {
    static var current: NSPasteboard {
        TestInstance.enabled ? NSPasteboard(name: NSPasteboard.Name("\(Edition.identifier).clipboard")) : .general
    }
}
