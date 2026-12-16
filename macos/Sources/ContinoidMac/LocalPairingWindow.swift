import AppKit
import CoreImage.CIFilterBuiltins
import Network
import SwiftUI

/// The browser page serves exactly two resources on the selected LAN address while this window is open.
@MainActor
final class LocalPairingPage: ObservableObject {
    @Published private(set) var url: URL?
    @Published private(set) var failed = false
    let installer = Bundle.main.url(forResource: "Continoid-Android", withExtension: "apk")
    private let host: String
    private let deviceID: String
    private let token = UUID().uuidString.lowercased().replacingOccurrences(of: "-", with: "")
    private var listener: NWListener?
    private var clients: [UUID: NWConnection] = [:]

    init(host: String, deviceID: String) {
        self.host = host
        self.deviceID = deviceID
    }

    func start() {
        guard listener == nil else { return }
        guard UUID(uuidString: deviceID) != nil else { failed = true; return }
        do {
            let params = NWParameters.tcp
            params.requiredLocalEndpoint = .hostPort(host: NWEndpoint.Host(host), port: .any)
            let server = try NWListener(using: params)
            listener = server
            server.stateUpdateHandler = { [weak self, weak server] state in
                MainActor.assumeIsolated {
                    guard let self, let server, self.listener === server else { return }
                    switch state {
                    case .ready:
                        if let port = server.port {
                            self.url = URL(string: "http://\(self.host):\(port.rawValue)/\(self.token)")
                        }
                    case .failed:
                        self.stop()
                        self.failed = true
                    default: break
                    }
                }
            }
            server.newConnectionHandler = { [weak self] connection in
                MainActor.assumeIsolated {
                    guard let self, self.clients.count < 8 else { connection.cancel(); return }
                    let id = UUID()
                    self.clients[id] = connection
                    connection.start(queue: .main)
                    self.read(connection, id: id, data: Data())
                    DispatchQueue.main.asyncAfter(deadline: .now() + 60) { [weak self] in self?.end(id) }
                }
            }
            server.start(queue: .main)
            DispatchQueue.main.asyncAfter(deadline: .now() + 600) { [weak self, weak server] in
                guard let self, let server, self.listener === server else { return }
                self.stop()
                self.failed = true
            }
        } catch {
            failed = true
        }
    }

    func stop() {
        listener?.cancel()
        listener = nil
        for client in clients.values { client.cancel() }
        clients.removeAll()
        url = nil
    }

    private func end(_ id: UUID) {
        clients.removeValue(forKey: id)?.cancel()
    }

    private func read(_ client: NWConnection, id: UUID, data: Data) {
        client.receive(minimumIncompleteLength: 1, maximumLength: 4096 - data.count) { [weak self, weak client] bytes, _, complete, error in
            MainActor.assumeIsolated {
                guard let self, let client else { return }
                guard let bytes, error == nil else { self.end(id); return }
                var buffer = data
                buffer.append(bytes)
                if let end = buffer.range(of: Data("\r\n\r\n".utf8)),
                   let headers = String(data: buffer[..<end.lowerBound], encoding: .utf8) {
                    self.respond(to: headers, client: client, id: id)
                } else if complete || buffer.count >= 4096 {
                    self.end(id)
                } else {
                    self.read(client, id: id, data: buffer)
                }
            }
        }
    }

    private func respond(to headers: String, client: NWConnection, id: UUID) {
        let lines = headers.components(separatedBy: "\r\n")
        let first = lines.first?.split(separator: " ") ?? []
        let browserHost = url?.host.map { "\($0):\(url?.port ?? 0)" }
        let hostHeader = lines.dropFirst().first { $0.lowercased().hasPrefix("host:") }?
            .dropFirst(5).trimmingCharacters(in: .whitespaces)
        guard first.count == 3, first[0] == "GET", hostHeader == browserHost else { end(id); return }
        switch first[1] {
        case "/\(token)":
            let install = installer == nil ? "" : #" <p><a href="/\#(token)/android.apk">Install or update Android app</a></p>"#
            let link = "continoid://lan-pair?host=\(host)&amp;port=\(TestInstance.listeningPort)&amp;device=\(deviceID)"
            let html = """
            <!doctype html><html lang="en"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Pair with Continoid</title><h1>Pair with Continoid</h1>
            <p>Keep this Mac and phone on the same local network.</p>
            \(install)
            <p><a href="\(link)">Open Continoid to pair</a></p>
            <p>Check that both devices show the same six-digit code before approving.</p></html>
            """
            reply(client, id: id, status: "200 OK", type: "text/html; charset=utf-8", data: Data(html.utf8))
        case "/\(token)/android.apk":
            guard let installer, let data = try? Data(contentsOf: installer, options: .mappedIfSafe),
                  data.count <= 150_000_000 else { end(id); return }
            reply(client, id: id, status: "200 OK", type: "application/vnd.android.package-archive", data: data)
        default:
            reply(client, id: id, status: "404 Not Found", type: "text/plain", data: Data())
        }
    }

    private func reply(_ client: NWConnection, id: UUID, status: String, type: String, data: Data) {
        let head = "HTTP/1.1 \(status)\r\nContent-Type: \(type)\r\nContent-Length: \(data.count)\r\n"
            + "Connection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n"
            + "X-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'none'; frame-ancestors 'none'\r\n\r\n"
        client.send(content: Data(head.utf8), completion: .contentProcessed { [weak client, weak self] error in
            MainActor.assumeIsolated {
                guard let client, let self else { return }
                if error != nil { self.end(id); return }
                client.send(content: data, contentContext: .finalMessage, isComplete: true,
                            completion: .contentProcessed { [weak self] _ in
                    MainActor.assumeIsolated { self?.end(id) }
                })
            }
        })
    }
}

@MainActor
final class LocalPairingWindow: NSObject, NSWindowDelegate {
    private static let shared = LocalPairingWindow()
    private var window: NSWindow?
    private var page: LocalPairingPage?

    static func show(pairing: PairingCoordinator) {
        shared.present(pairing: pairing)
    }

    private func present(pairing: PairingCoordinator) {
        if let window { ContinoidWindows.activateAndShow(window); return }
        let names = localInterfaceNames()
        let addresses = localIPv4Networks().compactMap { network -> String? in
            let ip = network.address
            guard ip >> 24 == 10 || ip >> 20 == 0xAC1 || ip >> 16 == 0xC0A8 else { return nil }
            return [24, 16, 8, 0].map { String((ip >> $0) & 255) }.joined(separator: ".")
        }
        let host = addresses.first { names[$0] == "en0" } ?? addresses.first { names[$0]?.hasPrefix("en") == true }
            ?? addresses.first
        guard let host else {
            let alert = NSAlert()
            alert.messageText = L10n.text("localPair.noNetwork", fallback: "Connect this Mac to a local IPv4 network to pair by QR code.")
            alert.runModal()
            return
        }
        let page = LocalPairingPage(host: host, deviceID: pairing.localPairingDeviceID)
        let view = LocalPairingView(page: page, arm: { [weak pairing] in pairing?.armPairing() })
        let window = NSWindow(contentViewController: NSHostingController(rootView: view))
        window.title = L10n.text("localPair.title", fallback: "Pair with a QR code")
        window.styleMask = [.titled, .closable]
        window.isReleasedWhenClosed = false
        window.delegate = self
        self.page = page
        self.window = window
        page.start()
        pairing.armPairing()
        ContinoidWindows.activateAndShow(window)
    }

    func windowWillClose(_ notification: Notification) {
        page?.stop()
        page = nil
        window = nil
    }
}

private struct LocalPairingView: View {
    @ObservedObject var page: LocalPairingPage
    let arm: () -> Void

    var body: some View {
        VStack(spacing: 14) {
            if let url = page.url, let image = qrImage(url) {
                Image(nsImage: image).interpolation(.none).resizable().frame(width: 200, height: 200)
                    .accessibilityLabel(L10n.text("localPair.title", fallback: "Pair with a QR code"))
                Text(L10n.text("localPair.instructions", fallback: "Scan with your phone’s camera. Open Continoid and check that the six-digit code matches."))
                Text(url.absoluteString).font(.caption.monospaced()).textSelection(.enabled)
                Button(L10n.text("localPair.allow", fallback: "Allow pairing for two more minutes"), action: arm)
                if page.installer == nil {
                    Text(L10n.text("localPair.noInstaller", fallback: "Install Continoid on the phone first to use this QR code."))
                        .foregroundStyle(.secondary)
                }
            } else if page.failed {
                Text(L10n.text("localPair.closed", fallback: "The local pairing page closed. Open this window again to get a new code."))
            } else {
                ProgressView()
            }
        }
        .multilineTextAlignment(.center)
        .padding(22)
        .frame(width: 410)
    }

    private func qrImage(_ url: URL) -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(url.absoluteString.utf8)
        guard let pattern = filter.outputImage else { return nil }
        let canvas = pattern.extent.insetBy(dx: -4, dy: -4)
        let white = CIImage(color: CIColor.white).cropped(to: canvas)
        let output = pattern.composited(over: white).transformed(by: CGAffineTransform(scaleX: 5, y: 5))
        guard let image = CIContext().createCGImage(output, from: output.extent) else { return nil }
        return NSImage(cgImage: image, size: output.extent.size)
    }
}
