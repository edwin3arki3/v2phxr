import Combine
import Foundation
import UserNotifications

/// Where traffic comes out, as the internet sees it.
struct ExitInfo: Equatable {
    var ip: String
    var countryCode: String?
    var countryName: String?
}

/// Asks a public service which address the phone's traffic arrives from. The same services the desktop app asks.
/// With the VPN on, the question travels through the tunnel like everything else, so the answer is the exit.
enum ExitCheck {
    private static let urls = ["https://api.ip.sb/geoip", "https://api.ipapi.is"]

    static func fetch() async -> ExitInfo? {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 8
        configuration.timeoutIntervalForResource = 10
        configuration.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        configuration.waitsForConnectivity = false
        let session = URLSession(configuration: configuration)
        defer { session.finishTasksAndInvalidate() }

        for text in urls {
            guard let url = URL(string: text) else { continue }
            var request = URLRequest(url: url)
            request.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
            guard let (data, response) = try? await session.data(for: request),
                  (response as? HTTPURLResponse)?.statusCode == 200,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let ip = json["ip"] as? String, !ip.isEmpty
            else { continue }
            let location = json["location"] as? [String: Any]
            let code = (json["country_code"] as? String) ?? (location?["country_code"] as? String)
            let name = (json["country"] as? String) ?? (location?["country"] as? String)
            return ExitInfo(ip: ip, countryCode: code, countryName: name)
        }
        return nil
    }
}

/// What the Home screen shows beyond the switch itself: the exit, and whether traffic is going around the tunnel.
@MainActor
final class Session: ObservableObject {
    let store: Store
    let vpn: VPN

    @Published private(set) var exit: ExitInfo?
    @Published private(set) var checking = false
    /// True when the VPN says it is on but the internet still sees the phone's own address.
    @Published private(set) var leak = false
    /// True when the exit could not be checked at all: on, but nothing answered.
    @Published private(set) var unanswered = false

    /// The phone's own public address, learned while the VPN is off. What a leak is measured against.
    private var ownAddress: String? {
        get { UserDefaults.standard.string(forKey: "ownAddress") }
        set { UserDefaults.standard.set(newValue, forKey: "ownAddress") }
    }

    private var watch: AnyCancellable?
    private var round = 0

    init(store: Store, vpn: VPN) {
        self.store = store
        self.vpn = vpn
        watch = vpn.$phase
            .removeDuplicates()
            .sink { [weak self] phase in
                Task { @MainActor in await self?.phaseChanged(phase) }
            }
    }

    func connectOrDisconnect() async {
        switch vpn.phase {
        case .off:
            guard let server = store.selected else {
                vpn.failure = "Add a server first."
                return
            }
            await vpn.connect(to: server, fragment: store.fragment)
        case .connecting, .on:
            vpn.disconnect()
        case .disconnecting:
            break
        }
    }

    /// Picks a server; while connected, moves the connection to it.
    func use(_ server: Server) async {
        let changed = store.selected?.id != server.id
        store.select(server)
        if changed, vpn.phase == .on || vpn.phase == .connecting {
            await vpn.reconnect(to: server, fragment: store.fragment)
        }
    }

    /// Once the VPN has come up for the first time, iOS asks whether v2pher may notify: that is when the reason
    /// is plain, since the notices are about the VPN going down. iOS asks only once; later calls do nothing.
    private func askForNotifications() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    func checkAgain() async {
        await phaseChanged(vpn.phase)
    }

    private func phaseChanged(_ phase: VPN.Phase) async {
        round += 1
        let mine = round
        switch phase {
        case .on:
            askForNotifications()
            exit = nil
            leak = false
            unanswered = false
            checking = true
            var found: ExitInfo?
            // The first seconds of a tunnel can drop a request; ask a few times before giving up
            for attempt in 0..<3 {
                try? await Task.sleep(nanoseconds: attempt == 0 ? 600_000_000 : 1_500_000_000)
                guard mine == round else { return }
                found = await ExitCheck.fetch()
                guard mine == round else { return }
                if found != nil { break }
            }
            checking = false
            exit = found
            unanswered = found == nil
            if let found {
                leak = found.ip == ownAddress
                if !leak, let code = found.countryCode, let id = store.selected?.id {
                    store.setCountry(code, for: id)
                }
            }
        case .off:
            exit = nil
            leak = false
            unanswered = false
            checking = false
            // Learn the phone's own address for the next leak check
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard mine == round else { return }
            if let own = await ExitCheck.fetch(), mine == round {
                ownAddress = own.ip
            }
        case .connecting, .disconnecting:
            exit = nil
            leak = false
            unanswered = false
            checking = false
        }
    }
}
