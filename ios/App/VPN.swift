import Foundation
import NetworkExtension

/// The switch: starts and stops the tunnel extension through iOS, and follows what it is doing.
@MainActor
final class VPN: ObservableObject {
    enum Phase: Equatable {
        case off, connecting, on, disconnecting
    }

    @Published private(set) var phase: Phase = .off
    @Published private(set) var connectedSince: Date?
    @Published private(set) var up: UInt64 = 0
    @Published private(set) var down: UInt64 = 0
    /// Why the last attempt failed, until the next one.
    @Published var failure: String?

    private var manager: NETunnelProviderManager?
    private var observer: NSObjectProtocol?
    private var statsTimer: Timer?
    private var wasStarting = false

    init() {
        observer = NotificationCenter.default.addObserver(
            forName: .NEVPNStatusDidChange,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in self?.refresh() }
        }
        Task { await load() }
    }

    func load() async {
        let managers = (try? await NETunnelProviderManager.loadAllFromPreferences()) ?? []
        manager = managers.first
        refresh()
    }

    func connect(to server: Server, fragment: String?) async {
        failure = nil
        let request = TunnelRequest(link: server.link, name: server.name, fragment: fragment)
        do {
            try JSONEncoder().encode(request).write(to: Shared.requestURL, options: .atomic)

            let manager = self.manager ?? NETunnelProviderManager()
            let proto = (manager.protocolConfiguration as? NETunnelProviderProtocol) ?? NETunnelProviderProtocol()
            proto.providerBundleIdentifier = Shared.tunnelBundleID
            proto.serverAddress = "v2pher"
            manager.protocolConfiguration = proto
            manager.localizedDescription = "v2pher"
            manager.isEnabled = true
            // Saving is what makes iOS ask, the first time, whether v2pher may add a VPN
            try await manager.saveToPreferences()
            try await manager.loadFromPreferences()
            self.manager = manager

            wasStarting = true
            try manager.connection.startVPNTunnel()
            refresh()
        } catch {
            wasStarting = false
            failure = Self.explain(error)
            refresh()
        }
    }

    func disconnect() {
        wasStarting = false
        manager?.connection.stopVPNTunnel()
    }

    /// Stops and starts again, for a change of server while connected.
    func reconnect(to server: Server, fragment: String?) async {
        if phase != .off {
            disconnect()
            for _ in 0..<50 where phase != .off {
                try? await Task.sleep(nanoseconds: 100_000_000)
            }
        }
        await connect(to: server, fragment: fragment)
    }

    // MARK: -

    private func refresh() {
        let status = manager?.connection.status ?? .disconnected
        let before = phase
        switch status {
        case .connected:
            phase = .on
        case .connecting, .reasserting:
            phase = .connecting
        case .disconnecting:
            phase = .disconnecting
        default:
            phase = .off
        }
        connectedSince = phase == .on ? manager?.connection.connectedDate : nil

        if phase == .on {
            wasStarting = false
            startStats()
        } else {
            stopStats()
        }
        if phase == .off, before != .off || wasStarting {
            // It went down: if it never came up, the tunnel left a sentence saying why
            if wasStarting || before == .connecting {
                let text = (try? String(contentsOf: Shared.lastErrorURL, encoding: .utf8)) ?? ""
                if !text.isEmpty {
                    failure = text
                }
            }
            wasStarting = false
        }
        if phase == .off {
            up = 0
            down = 0
        }
    }

    private func startStats() {
        guard statsTimer == nil else { return }
        statsTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.askStats() }
        }
    }

    private func stopStats() {
        statsTimer?.invalidate()
        statsTimer = nil
    }

    private func askStats() {
        guard let session = manager?.connection as? NETunnelProviderSession else { return }
        try? session.sendProviderMessage(Data([1])) { [weak self] answer in
            guard let answer, answer.count >= 16 else { return }
            let up = answer.subdata(in: 0..<8).withUnsafeBytes { $0.loadUnaligned(as: UInt64.self) }
            let down = answer.subdata(in: 8..<16).withUnsafeBytes { $0.loadUnaligned(as: UInt64.self) }
            Task { @MainActor in
                self?.up = UInt64(littleEndian: up)
                self?.down = UInt64(littleEndian: down)
            }
        }
    }

    private static func explain(_ error: Error) -> String {
        let ns = error as NSError
        if ns.domain == NEVPNErrorDomain, ns.code == NEVPNError.configurationReadWriteFailed.rawValue {
            return "iOS did not save the VPN. Allow v2pher to add VPN configurations when it asks."
        }
        if ns.domain == NEVPNErrorDomain, ns.code == NEVPNError.configurationInvalid.rawValue {
            return "iOS refused the VPN configuration."
        }
        return error.localizedDescription
    }
}
