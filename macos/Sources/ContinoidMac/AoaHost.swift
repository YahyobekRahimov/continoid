import CAoaHost
import Foundation
import Network

let usbHandoffTimeout: TimeInterval = 15

/// Android Open Accessory carries one ordinary Continoid session over USB. A small, fixed-size
/// record keeps the boundaries of Android's accessory file descriptor and the host bulk transfers
/// independent of the TCP stream's read sizes. Pairing and data authentication remain in Session.
enum AoaPacket {
    // One byte below Android’s 16 KiB buffer forces a short USB packet at any bus speed.
    static let bytes = 16_383
    static let maximumPayload = bytes - 2
    static let hello = Data("continoid-aoa/1".utf8)
    static let ready = Data("ready".utf8)
    static let end = Data(count: bytes)

    static func encode(_ payload: Data) -> Data? {
        guard !payload.isEmpty, payload.count <= maximumPayload else { return nil }
        var packet = Data(count: bytes)
        packet[0] = UInt8(payload.count >> 8)
        packet[1] = UInt8(payload.count & 0xff)
        packet.replaceSubrange(2..<(2 + payload.count), with: payload)
        return packet
    }

    static func decode(_ packet: Data) -> Data? {
        guard packet.count == bytes else { return nil }
        let length = Int(packet[packet.startIndex]) << 8 | Int(packet[packet.startIndex + 1])
        guard (1...maximumPayload).contains(length) else { return nil }
        return packet.subdata(in: (packet.startIndex + 2)..<(packet.startIndex + 2 + length))
    }
}

/// The loopback endpoint is private to this process's USB bridge. The normal session listener is
/// never marked as wired just because a local socket or a private IP address connected to it.
final class AoaHost {
    private let queue = DispatchQueue(label: "com.continoid.app.aoa.host")
    private let deviceID: String
    private let accepted: (NWConnection) -> Void
    private var listener: NWListener?
    private var timer: DispatchSourceTimer?
    private var probed = Set<UInt64>()
    private var bridges: [UInt64: AoaBridge] = [:]
    private var retryAt: [UInt64: Date] = [:]

    init(deviceID: String, accepted: @escaping (NWConnection) -> Void) {
        self.deviceID = deviceID
        self.accepted = accepted
    }

    func start() {
        queue.async { [weak self] in self?.startListener() }
    }

    private func startListener() {
        guard listener == nil else { return }
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        let parameters = NWParameters(tls: nil, tcp: tcp)
        parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        guard let listener = try? NWListener(using: parameters) else { return }
        listener.newConnectionHandler = { [accepted] connection in
            DispatchQueue.main.async { accepted(connection) }
        }
        listener.stateUpdateHandler = { [weak self, weak listener] state in
            guard let self, let listener else { return }
            if case .ready = state, let port = listener.port { self.watch(port: port) }
        }
        self.listener = listener
        listener.start(queue: queue)
    }

    private func watch(port: NWEndpoint.Port) {
        guard timer == nil else { return }
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now(), repeating: .seconds(2), leeway: .milliseconds(300))
        timer.setEventHandler { [weak self] in self?.scan(port: port) }
        self.timer = timer
        timer.resume()
    }

    private func scan(port: NWEndpoint.Port) {
        let devices = Set(CTAOADeviceIDs().map(\.uint64Value))
        probed.formIntersection(devices)
        for id in devices.subtracting(probed) {
            probed.insert(id)
            _ = CTAOAStart(id)
        }
        let interfaces = Set(CTAOAInterfaceIDs().map(\.uint64Value))
        for id in bridges.keys.filter({ !interfaces.contains($0) }) {
            bridges.removeValue(forKey: id)?.close()
        }
        retryAt = retryAt.filter { interfaces.contains($0.key) }
        for id in interfaces where bridges[id] == nil && (retryAt[id] ?? .distantPast) <= Date() {
            guard let channel = CTAOAChannel(registryID: id) else {
                retryAt[id] = Date().addingTimeInterval(5)
                continue
            }
            let bridge = AoaBridge(channel: channel, deviceID: deviceID, port: port)
            bridges[id] = bridge
            bridge.onClose = { [weak self, weak bridge] in
                self?.queue.async { [weak self, weak bridge] in
                    guard let self, let bridge, self.bridges[id] === bridge else { return }
                    self.bridges.removeValue(forKey: id)
                    self.retryAt[id] = Date().addingTimeInterval(3)
                }
            }
            bridge.start()
        }
    }

    deinit {
        timer?.cancel()
        listener?.cancel()
        bridges.values.forEach { $0.close() }
    }
}

private final class AoaBridge {
    private let channel: CTAOAChannel
    private let deviceID: String
    private let socket: NWConnection
    private let readQueue = DispatchQueue(label: "com.continoid.app.aoa.read", qos: .userInitiated)
    private let socketQueue = DispatchQueue(label: "com.continoid.app.aoa.socket", qos: .userInitiated)
    private let writeQueue = DispatchQueue(label: "com.continoid.app.aoa.write", qos: .userInitiated)
    private let lock = NSLock()
    private var closed = false
    var onClose: () -> Void = {}

    init(channel: CTAOAChannel, deviceID: String, port: NWEndpoint.Port) {
        self.channel = channel
        self.deviceID = deviceID
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        socket = NWConnection(host: "127.0.0.1", port: port, using: NWParameters(tls: nil, tcp: tcp))
    }

    func start() {
        readQueue.async { [weak self] in
            guard let self else { return }
            // Android opens the accessory only after the system grants this app access. Until that
            // point do not create a session or deliver any data to the main application.
            guard self.channel.readPacket().flatMap(AoaPacket.decode) == AoaPacket.hello,
                  let reply = AoaPacket.encode(Data(self.deviceID.utf8)), self.channel.writePacket(reply),
                  self.channel.readPacket().flatMap(AoaPacket.decode) == AoaPacket.ready else {
                self.close()
                return
            }
            self.socket.stateUpdateHandler = { [weak self] state in
                guard let self else { return }
                switch state {
                case .ready:
                    self.receiveSocket()
                    self.readQueue.async { [weak self] in self?.receiveUSB() }
                case .failed, .cancelled: self.close()
                default: break
                }
            }
            self.socket.start(queue: self.socketQueue)
        }
    }

    private func receiveSocket() {
        socket.receive(minimumIncompleteLength: 1, maximumLength: AoaPacket.maximumPayload) { [weak self] data, _, ended, error in
            guard let self else { return }
            // A blocking bulk OUT must never prevent NWConnection from completing a concurrent
            // bulk IN delivery. Keep the socket callbacks and USB writes on separate queues.
            self.writeQueue.async { [weak self] in
                guard let self else { return }
                if let data, !data.isEmpty {
                    guard let packet = AoaPacket.encode(data), self.channel.writePacket(packet) else { self.close(); return }
                }
                if ended || error != nil {
                    // A fresh bridge can be established if an in-progress transfer deferred this dial.
                    _ = self.channel.writePacket(AoaPacket.end)
                    self.close()
                } else { self.receiveSocket() }
            }
        }
    }

    private func receiveUSB() {
        while !lock.withLock({ closed }) {
            guard let data = channel.readPacket().flatMap(AoaPacket.decode) else { break }
            let sent = DispatchSemaphore(value: 0)
            socket.send(content: data, completion: .contentProcessed { [weak self] error in
                if error != nil { self?.close() }
                sent.signal()
            })
            if sent.wait(timeout: .now() + 10) == .timedOut { break }
        }
        close()
    }

    func close() {
        let first = lock.withLock {
            guard !closed else { return false }
            closed = true
            return true
        }
        guard first else { return }
        socket.cancel()
        channel.close()
        onClose()
    }
}
