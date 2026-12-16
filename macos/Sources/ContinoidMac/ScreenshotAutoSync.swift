import AppKit

/// Automatically send new Mac screenshots to the selected phone through Files.
@MainActor
final class ScreenshotAutoSync {
    static let shared = ScreenshotAutoSync()

    static let defaultsKey = "settings.autoScreenshotSync"

    private(set) var enabled: Bool
    private var onCapture: ((URL) -> Void)?
    private var sources: [DispatchSourceFileSystemObject] = []
    private var seen: Set<URL> = []
    private var watchedDirectories: [URL] = []
    private var pendingCheck: DispatchWorkItem?
    private let defaults: UserDefaults

    private init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        enabled = defaults.object(forKey: Self.defaultsKey) as? Bool ?? false
    }

    func start(onCapture: @escaping (URL) -> Void) {
        self.onCapture = onCapture
        refresh()
    }

    func setEnabled(_ enabled: Bool) {
        guard self.enabled != enabled else { return }
        self.enabled = enabled
        defaults.set(enabled, forKey: Self.defaultsKey)
        refresh()
    }

    private func refresh() {
        stopWatching()
        guard enabled else { return }
        watchedDirectories = screenshotDirectories()
        seen = Set(watchedDirectories.flatMap(screenshots(in:)))
        for directory in watchedDirectories {
            watch(directory)
        }
    }

    private func watch(_ directory: URL) {
        let descriptor = open(directory.path, O_EVTONLY)
        guard descriptor >= 0 else { return }
        let source = DispatchSource.makeFileSystemObjectSource(
            fileDescriptor: descriptor, eventMask: [.write, .rename, .extend], queue: .main
        )
        source.setEventHandler { [weak self] in self?.scheduleCheck() }
        source.setCancelHandler { close(descriptor) }
        source.resume()
        sources.append(source)
    }

    private func stopWatching() {
        for source in sources { source.cancel() }
        sources = []
        pendingCheck?.cancel()
        pendingCheck = nil
    }

    private func scheduleCheck() {
        pendingCheck?.cancel()
        let work = DispatchWorkItem { [weak self] in self?.checkForNewScreenshots() }
        pendingCheck = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8, execute: work)
    }

    private func checkForNewScreenshots() {
        guard enabled else { return }
        let current = Set(watchedDirectories.flatMap(screenshots(in:)))
        let new = current.subtracting(seen)
        seen = current
        for url in new.sorted(by: { $0.path < $1.path }) where isRecent(url) {
            onCapture?(url)
        }
    }

    /// An incoming file saved in the capture folder must not be echoed back to the phone.
    func ignoreReceived(_ urls: [URL]) {
        guard enabled else { return }
        for url in urls.map(\.standardizedFileURL)
        where watchedDirectories.contains(url.deletingLastPathComponent()) {
            seen.insert(url)
        }
    }

    private func isRecent(_ url: URL) -> Bool {
        guard let created = try? url.resourceValues(forKeys: [.creationDateKey, .contentModificationDateKey]) else {
            return false
        }
        let date = created.creationDate ?? created.contentModificationDate ?? .distantPast
        return abs(date.timeIntervalSinceNow) < 120
    }

    private func screenshots(in directory: URL) -> [URL] {
        let contents = (try? FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: [.creationDateKey, .contentModificationDateKey, .isRegularFileKey],
            options: [.skipsHiddenFiles]
        )) ?? []
        return contents.map(\.standardizedFileURL).filter { url in
            guard let values = try? url.resourceValues(forKeys: [.isRegularFileKey]), values.isRegularFile == true else {
                return false
            }
            let extensionName = url.pathExtension.lowercased()
            guard ["png", "jpg", "jpeg", "heic", "tiff"].contains(extensionName) else { return false }
            let name = url.lastPathComponent.lowercased()
            return screenshotPrefixes.contains { name.hasPrefix($0) }
        }
    }

    private var screenshotPrefixes: [String] {
        ["screen shot", "screenshot", "снимок экрана", "bildschirmfoto", "capture d'écran", "captura de pantalla"]
    }

    /// macOS uses Desktop unless a custom destination is set.
    private func screenshotDirectories() -> [URL] {
        if let location = UserDefaults(suiteName: "com.apple.screencapture")?.string(forKey: "location"),
           !location.isEmpty {
            return [URL(fileURLWithPath: (location as NSString).expandingTildeInPath, isDirectory: true).standardizedFileURL]
        }
        return Array(FileManager.default.urls(for: .desktopDirectory, in: .userDomainMask).prefix(1))
            .map(\.standardizedFileURL)
    }
}
