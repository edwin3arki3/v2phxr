import Foundation
import NetworkExtension

/// The tunnel. iOS starts this extension when the switch is turned on (in the app or in Settings), hands it a
/// virtual interface, and every packet the phone sends goes into it. Xray reads those packets straight from the
/// interface with its own TUN inbound and sends them on through the chosen server.
final class PacketTunnelProvider: NEPacketTunnelProvider {
    private var interfaceName = ""
    private var counters = ByteCounters()

    private struct StartFailure: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        SharedLog.reset(Shared.tunnelLogURL)
        SharedLog.reset(Shared.coreLogURL)
        try? Data().write(to: Shared.lastErrorURL)

        func fail(_ message: String) {
            SharedLog.write("Stopped: \(message)")
            try? message.data(using: .utf8)?.write(to: Shared.lastErrorURL)
            Notify.post(title: "VPN Could Not Connect", body: message)
            completionHandler(StartFailure(message: message))
        }

        guard let data = try? Data(contentsOf: Shared.requestURL),
              let request = try? JSONDecoder().decode(TunnelRequest.self, from: data),
              let link = ShareLink.parse(request.link)
        else {
            fail("No server is chosen. Open v2pher and pick one.")
            return
        }

        DispatchQueue.global(qos: .userInitiated).async {
            SharedLog.write("Starting: \(request.name) (\(link.scheme), Xray \(XrayCore.version))")

            let converted = XrayCore.outbound(ofLink: request.link)
            guard let outbound = converted.outbound else {
                fail("The core could not read this server's link: \(converted.error)")
                return
            }

            // The server's name is looked up now, while the phone's own DNS is still in charge
            var addresses: [String] = []
            if !link.hostIsAddress {
                addresses = Resolver.addresses(of: link.host)
                if addresses.isEmpty {
                    SharedLog.write("The name \(link.host) did not resolve; leaving it to the core.")
                } else {
                    SharedLog.write("\(link.host) is \(addresses.joined(separator: ", "))")
                }
            }

            // What goes around the VPN, as the user left it on the Excluded page
            let exclusions = Exclusions.load()
            if exclusions.count > 0 {
                SharedLog.write("Excluded: \(exclusions.entries.count) listed, local network \(exclusions.localNetwork ? "direct" : "through the VPN")\(exclusions.iranianSites ? ", .ir sites direct" : "")")
            }

            self.setTunnelNetworkSettings(Self.networkSettings(exclusions)) { error in
                if let error {
                    fail("iOS refused the tunnel settings: \(error.localizedDescription)")
                    return
                }
                DispatchQueue.global(qos: .userInitiated).async {
                    guard let fd = self.findInterface() else {
                        fail("The tunnel interface was not found.")
                        return
                    }
                    guard let config = XrayConfig.build(
                        outbound: outbound,
                        link: link,
                        appFragment: request.fragment,
                        addresses: addresses,
                        exclusions: exclusions,
                        tunFD: fd
                    ) else {
                        fail("The configuration could not be written.")
                        return
                    }
                    let started = XrayCore.run(config: config)
                    guard started.ok else {
                        fail("The core did not start: \(started.error)")
                        return
                    }
                    self.counters = ByteCounters()
                    SharedLog.write("Connected on \(self.interfaceName).")
                    Notify.clear()
                    completionHandler(nil)
                }
            }
        }
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        let answer = XrayCore.stop()
        SharedLog.write(answer.ok ? "Disconnected (reason \(reason.rawValue))." : "Stopping the core: \(answer.error)")
        guard let words = Notify.words(for: reason) else {
            completionHandler()
            return
        }
        // iOS ends this process soon after the handler is called, so the notice is handed over first
        let once = FinishOnce(completionHandler)
        Notify.post(title: words.title, body: words.body) { once.run() }
        DispatchQueue.global().asyncAfter(deadline: .now() + 1.5) { once.run() }
    }

    /// The app asks for the session's traffic: 16 bytes back, upload then download, little-endian.
    override func handleAppMessage(_ messageData: Data, completionHandler: ((Data?) -> Void)?) {
        guard let completionHandler else { return }
        let totals = counters.read(interface: interfaceName)
        var answer = Data()
        withUnsafeBytes(of: totals.up.littleEndian) { answer.append(contentsOf: $0) }
        withUnsafeBytes(of: totals.down.littleEndian) { answer.append(contentsOf: $0) }
        completionHandler(answer)
    }

    // MARK: -

    private static func networkSettings(_ exclusions: Exclusions) -> NEPacketTunnelNetworkSettings {
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: "254.1.1.1")
        settings.mtu = NSNumber(value: XrayConfig.mtu)

        let v4 = NEIPv4Settings(addresses: ["198.18.0.1"], subnetMasks: ["255.255.255.252"])
        v4.includedRoutes = [NEIPv4Route.default()]
        // Excluded addresses never enter the tunnel at all: iOS sends them out the ordinary way
        var around4: [NEIPv4Route] = [
            NEIPv4Route(destinationAddress: "169.254.0.0", subnetMask: "255.255.0.0"),
        ]
        if exclusions.localNetwork {
            // The local network stays reachable: printers, the router's page, AirPlay
            around4.append(NEIPv4Route(destinationAddress: "10.0.0.0", subnetMask: "255.0.0.0"))
            around4.append(NEIPv4Route(destinationAddress: "172.16.0.0", subnetMask: "255.240.0.0"))
            around4.append(NEIPv4Route(destinationAddress: "192.168.0.0", subnetMask: "255.255.0.0"))
        }
        for route in exclusions.routes4 {
            around4.append(NEIPv4Route(destinationAddress: route.address, subnetMask: route.mask))
        }
        v4.excludedRoutes = around4
        settings.ipv4Settings = v4

        // IPv6 goes into the tunnel as well, so that it cannot go around it
        let v6 = NEIPv6Settings(addresses: ["fd6e:a81b:704f:1211::1"], networkPrefixLengths: [64])
        v6.includedRoutes = [NEIPv6Route.default()]
        let around6 = exclusions.routes6.map {
            NEIPv6Route(destinationAddress: $0.address, networkPrefixLength: NSNumber(value: $0.prefix))
        }
        if !around6.isEmpty {
            v6.excludedRoutes = around6
        }
        settings.ipv6Settings = v6

        let dns = NEDNSSettings(servers: XrayConfig.dnsServers)
        dns.matchDomains = [""]
        settings.dnsSettings = dns
        return settings
    }

    /// The file descriptor of the utun interface NetworkExtension opened for us, and its name.
    private func findInterface() -> Int32? {
        var name = [CChar](repeating: 0, count: Int(IFNAMSIZ))
        for fd in Int32(0)...Int32(1024) {
            var length = socklen_t(name.count)
            // SYSPROTO_CONTROL = 2, UTUN_OPT_IFNAME = 2
            if getsockopt(fd, 2, 2, &name, &length) == 0 {
                let found = String(cString: name)
                if found.hasPrefix("utun") {
                    interfaceName = found
                    return fd
                }
            }
        }
        return nil
    }
}

/// Runs a completion once, whichever of several callers gets there first.
final class FinishOnce: @unchecked Sendable {
    private let lock = NSLock()
    private var action: (() -> Void)?

    init(_ action: @escaping () -> Void) {
        self.action = action
    }

    func run() {
        lock.lock()
        let action = self.action
        self.action = nil
        lock.unlock()
        action?()
    }
}

/// Looks a name up with the system resolver.
enum Resolver {
    static func addresses(of host: String) -> [String] {
        var hints = addrinfo()
        hints.ai_family = AF_UNSPEC
        hints.ai_socktype = SOCK_STREAM
        var result: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, nil, &hints, &result) == 0 else { return [] }
        defer { freeaddrinfo(result) }

        var found: [String] = []
        var next = result
        while let entry = next {
            var text = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(entry.pointee.ai_addr, entry.pointee.ai_addrlen, &text, socklen_t(text.count), nil, 0, NI_NUMERICHOST) == 0 {
                let address = String(cString: text)
                // A link-local address with a zone ("fe80::1%en0") is of no use to the core
                if !address.contains("%"), !found.contains(address) {
                    found.append(address)
                }
            }
            next = entry.pointee.ai_next
        }
        return Array(found.prefix(8))
    }
}

/// The traffic of the session, from the interface's own counters. They are 32-bit and wrap at 4 GB, so the
/// differences are added up.
struct ByteCounters {
    private var lastUp: UInt32?
    private var lastDown: UInt32?
    private(set) var up: UInt64 = 0
    private(set) var down: UInt64 = 0

    mutating func read(interface: String) -> (up: UInt64, down: UInt64) {
        guard !interface.isEmpty, let now = Self.raw(interface: interface) else {
            return (up, down)
        }
        if let lastUp, let lastDown {
            up += UInt64(now.up &- lastUp)
            down += UInt64(now.down &- lastDown)
        }
        lastUp = now.up
        lastDown = now.down
        return (up, down)
    }

    /// What the phone sent into the interface is its upload; what we wrote back to it is its download.
    private static func raw(interface: String) -> (up: UInt32, down: UInt32)? {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0 else { return nil }
        defer { freeifaddrs(list) }

        var next = list
        while let entry = next {
            defer { next = entry.pointee.ifa_next }
            guard let address = entry.pointee.ifa_addr,
                  address.pointee.sa_family == UInt8(AF_LINK),
                  String(cString: entry.pointee.ifa_name) == interface,
                  let data = entry.pointee.ifa_data
            else { continue }
            let stats = data.assumingMemoryBound(to: if_data.self).pointee
            return (stats.ifi_obytes, stats.ifi_ibytes)
        }
        return nil
    }
}
