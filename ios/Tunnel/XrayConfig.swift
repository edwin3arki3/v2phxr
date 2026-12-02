import Foundation

/// The Xray configuration the tunnel runs: the phone's packets come in through Xray's own TUN inbound (the file
/// descriptor NetworkExtension gives us), and leave through the chosen server.
///
/// Kept small on purpose. The extension may use about 50 MB, so there are no geoip/geosite files here: the rules
/// below are written as plain address ranges.
enum XrayConfig {
    static let mtu = 1500
    /// The DNS servers the phone is told to use. They are reached through the tunnel, where Xray answers for them.
    static let dnsServers = ["1.1.1.1", "8.8.8.8"]

    /// The phone itself and its link: never sent to the server
    static let ownRanges = ["169.254.0.0/16", "127.0.0.0/8", "fe80::/10", "::1/128"]
    /// The local network, which the user may keep direct or not
    static let localRanges = ["10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "fc00::/7"]

    /// - Parameters:
    ///   - outbound: the server, as the core read it from the link
    ///   - link: the same link taken apart, for its address and its own fragment setting
    ///   - appFragment: the app-wide fragment setting, nil when off
    ///   - addresses: what the server's name resolved to before the tunnel came up; empty for a numeric address
    static func build(
        outbound: [String: Any],
        link: ShareLink,
        appFragment: String?,
        addresses: [String],
        exclusions: Exclusions,
        tunFD: Int32
    ) -> String? {
        var proxy = outbound
        proxy["tag"] = "proxy"

        var stream = (proxy["streamSettings"] as? [String: Any]) ?? [:]
        let security = (stream["security"] as? String) ?? link.security

        // Fragmenting: the link's own setting first, then the app-wide one; never over masks the link brought
        // itself (fm=), and only where there is a TLS handshake to fragment.
        var finalmask = (stream["finalmask"] as? [String: Any]) ?? [:]
        let tcpMasks = (finalmask["tcp"] as? [Any]) ?? []
        if tcpMasks.isEmpty, security == "tls" || security == "reality" {
            let own = link.query["fm"] == nil ? Fragment.mask(link.query["fragment"], security: security) : nil
            if let mask = own ?? Fragment.mask(appFragment, security: security) {
                finalmask["tcp"] = [mask]
                stream["finalmask"] = finalmask
            }
        }

        var dns: [String: Any] = [
            "tag": "dns-in",
            "servers": dnsServers,
        ]
        // The server's own name is looked up once, before the tunnel takes over the phone's DNS, and pinned here.
        // Otherwise the core would have to ask for it through the very tunnel it is trying to build.
        if !addresses.isEmpty {
            dns["hosts"] = [link.host: addresses]
            var sockopt = (stream["sockopt"] as? [String: Any]) ?? [:]
            sockopt["domainStrategy"] = "UseIP"
            stream["sockopt"] = sockopt
        }
        if !stream.isEmpty {
            proxy["streamSettings"] = stream
        }

        let env: [String: Any] = ["xray.tun.fd": String(tunFD)]
        let log: [String: Any] = [
            "loglevel": "warning",
            "access": "none",
            "error": Shared.coreLogURL.path,
        ]

        let tunSettings: [String: Any] = ["name": "utun", "mtu": mtu]
        let sniffing: [String: Any] = ["enabled": true, "destOverride": ["http", "tls"]]
        let tun: [String: Any] = [
            "tag": "tun",
            "port": 0,
            "protocol": "tun",
            "settings": tunSettings,
            "sniffing": sniffing,
        ]

        let direct: [String: Any] = ["tag": "direct", "protocol": "freedom"]
        let block: [String: Any] = ["tag": "block", "protocol": "blackhole"]
        let dnsOut: [String: Any] = ["tag": "dns-out", "protocol": "dns"]
        let outbounds: [Any] = [proxy, direct, block, dnsOut]

        // The phone's DNS questions are answered by the core, which asks through the server
        let ruleDNS: [String: Any] = ["type": "field", "inboundTag": ["tun"], "port": "53", "outboundTag": "dns-out"]
        let ruleDNSOut: [String: Any] = ["type": "field", "inboundTag": ["dns-in"], "outboundTag": "proxy"]
        // What the user excluded goes out directly: addresses by number, sites by the name the connection asks for
        var directRanges = ownRanges + exclusions.addresses
        if exclusions.localNetwork {
            directRanges += localRanges
        }
        let rulePrivate: [String: Any] = ["type": "field", "ip": directRanges, "outboundTag": "direct"]
        let excludedDomains = exclusions.domainRules
        let ruleDomains: [String: Any] = ["type": "field", "domain": excludedDomains, "outboundTag": "direct"]
        // QUIC is refused so that apps fall back to TCP, which a proxy carries better and in less memory
        let ruleQUIC: [String: Any] = ["type": "field", "network": "udp", "port": "443", "outboundTag": "block"]
        var rules: [Any] = [ruleDNS, ruleDNSOut, rulePrivate]
        if !excludedDomains.isEmpty {
            rules.append(ruleDomains)
        }
        rules.append(ruleQUIC)
        let routing: [String: Any] = ["domainStrategy": "AsIs", "rules": rules]

        let level: [String: Any] = ["connIdle": 120, "handshake": 6]
        let levels: [String: Any] = ["0": level]
        let policy: [String: Any] = ["levels": levels]

        let config: [String: Any] = [
            "env": env,
            "log": log,
            "dns": dns,
            "inbounds": [tun],
            "outbounds": outbounds,
            "routing": routing,
            "policy": policy,
        ]

        guard JSONSerialization.isValidJSONObject(config),
              let data = try? JSONSerialization.data(withJSONObject: config, options: [.sortedKeys])
        else { return nil }
        return String(data: data, encoding: .utf8)
    }
}
