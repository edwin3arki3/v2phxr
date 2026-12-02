import Foundation

/// One routing rule: what it matches, and where that traffic goes.
///
/// Rules are tried from the top; the first one that matches a connection decides. Anything no rule matches goes
/// through the server.
struct RoutingRule: Codable, Equatable, Identifiable {
    enum Action: String, Codable, CaseIterable {
        /// Around the VPN, over the phone's own connection
        case direct
        /// Refused
        case block
        /// Through the server, even where a rule further down would say otherwise
        case proxy

        var word: String {
            switch self {
            case .direct: return "Direct"
            case .block: return "Block"
            case .proxy: return "Server"
            }
        }

        var tag: String {
            rawValue
        }
    }

    var id: String
    var name: String
    var action: Action
    var enabled: Bool
    /// Sites ("example.com", which covers everything under it), addresses and ranges ("203.0.113.0/24")
    var entries: [String]

    /// The ready-made rules come with the app: they can be switched and moved, not edited or removed.
    var builtIn: Bool {
        Self.builtIns.contains { $0.id == id }
    }

    var sites: [String] {
        entries.filter { Entry.kind(of: $0) == .domain }
    }

    var addresses: [String] {
        entries.filter { entry in
            guard let kind = Entry.kind(of: entry) else { return false }
            return kind != .domain
        }
    }

    /// What it matches, in a few words: "11 sites, 1 range".
    var summary: String {
        let siteCount = sites.count
        let addressCount = addresses.count
        var parts: [String] = []
        if siteCount > 0 {
            parts.append(siteCount == 1 ? "1 site" : "\(siteCount) sites")
        }
        if addressCount > 0 {
            parts.append(addressCount == 1 ? "1 range" : "\(addressCount) ranges")
        }
        return parts.isEmpty ? "Nothing yet" : parts.joined(separator: ", ")
    }

    // MARK: - Ready-made

    static let lanID = "lan"

    /// Short lists written into the app. The tunnel extension may use about 50 MB of memory, which leaves no room
    /// for the large geoip/geosite files other clients load, so these are compact on purpose.
    static let builtIns: [RoutingRule] = [
        RoutingRule(
            id: lanID,
            name: "Bypass LAN",
            action: .direct,
            enabled: true,
            entries: ["10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "fc00::/7"]
        ),
        RoutingRule(
            id: "apple",
            name: "Apple Services",
            action: .direct,
            enabled: false,
            entries: [
                "apple.com", "icloud.com", "icloud-content.com", "me.com", "mzstatic.com", "cdn-apple.com",
                "apple-cloudkit.com", "apple-dns.net", "itunes.com", "aaplimg.com", "apple.news",
                "17.0.0.0/8",
            ]
        ),
        RoutingRule(
            id: "ads",
            name: "Ads and Trackers",
            action: .block,
            enabled: false,
            entries: [
                "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com",
                "googletagmanager.com", "google-analytics.com", "adservice.google.com", "admob.com",
                "app-measurement.com", "adnxs.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com",
                "scorecardresearch.com", "moatads.com", "amazon-adsystem.com", "adsrvr.org",
                "rubiconproject.com", "pubmatic.com", "openx.net", "adcolony.com", "applovin.com",
                "unityads.unity3d.com", "chartboost.com", "vungle.com", "inmobi.com", "mopub.com",
                "appsflyer.com", "adjust.com", "yektanet.com", "tapsell.ir", "adivery.com", "mediaad.org",
                "sabavision.com",
            ]
        ),
        RoutingRule(
            id: "iran",
            name: "Sites in Iran",
            action: .direct,
            enabled: false,
            entries: ["ir"]
        ),
    ]

    /// What a ready-made rule is for, in a sentence.
    var note: String? {
        switch id {
        case Self.lanID:
            return "Keeps printers, your router and AirPlay reachable while the VPN is on."
        case "apple":
            return "App Store, iCloud and Apple's own services go straight out, with your own address."
        case "ads":
            return "A short list of well-known ad and tracking networks. It is not a full ad blocker and does not cover malware."
        case "iran":
            return "Every site whose name ends in .ir goes straight out. Iranian sites under other endings are not covered: the lists that know them are too large for the memory iOS gives a VPN."
        default:
            return nil
        }
    }
}

/// The Routing page as it is saved: the rules in their order, and the IPv6 choice.
///
/// Saved by the app the moment it changes; read by the tunnel when it starts, so a change applies from the next
/// connection.
struct RoutingSettings: Codable, Equatable {
    var rules: [RoutingRule] = RoutingRule.builtIns
    /// Off: IPv6 is refused inside the tunnel, and names are looked up for IPv4 only
    var ipv6 = true

    static var fileURL: URL { Shared.container.appendingPathComponent("routing.json") }

    static func load() -> RoutingSettings {
        guard let data = try? Data(contentsOf: fileURL),
              var saved = try? JSONDecoder().decode(RoutingSettings.self, from: data)
        else { return RoutingSettings() }
        saved.refreshBuiltIns()
        return saved
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) {
            try? data.write(to: Self.fileURL, options: .atomic)
        }
    }

    /// The ready-made rules take their name, action and list from this version of the app; only whether they are
    /// on, and where they stand, is the user's. One that a newer version added is put at the end.
    private mutating func refreshBuiltIns() {
        for builtIn in RoutingRule.builtIns {
            if let index = rules.firstIndex(where: { $0.id == builtIn.id }) {
                var fresh = builtIn
                fresh.enabled = rules[index].enabled
                rules[index] = fresh
            } else {
                rules.append(builtIn)
            }
        }
    }

    var active: [RoutingRule] {
        rules.filter { $0.enabled && !$0.entries.isEmpty }
    }

    /// How many rules send traffic around the VPN, for the count on Home.
    var directCount: Int {
        active.filter { $0.action == .direct }.count
    }

    var bypassLAN: Bool {
        rules.contains { $0.id == RoutingRule.lanID && $0.enabled }
    }

    /// The rules as the core's routing writes them, in order.
    var coreRules: [[String: Any]] {
        var result: [[String: Any]] = []
        for rule in active {
            let addresses = rule.addresses
            if !addresses.isEmpty {
                result.append(["type": "field", "ip": addresses, "outboundTag": rule.action.tag])
            }
            let sites = rule.sites.map { "domain:\($0)" }
            if !sites.isEmpty {
                result.append(["type": "field", "domain": sites, "outboundTag": rule.action.tag])
            }
        }
        return result
    }
}

/// Reading what the user typed into a rule.
enum Entry {
    enum Kind {
        case domain, address4, address6, range4, range6
    }

    /// What an entry is, or nil when it is none of the things a rule can match.
    static func kind(of entry: String) -> Kind? {
        let parts = entry.split(separator: "/", omittingEmptySubsequences: false)
        if parts.count == 2, let prefix = Int(parts[1]) {
            let base = String(parts[0])
            if isIPv4(base), (0...32).contains(prefix) { return .range4 }
            if isIPv6(base), (0...128).contains(prefix) { return .range6 }
            return nil
        }
        guard parts.count == 1 else { return nil }
        if isIPv4(entry) { return .address4 }
        if isIPv6(entry) { return .address6 }
        return isDomain(entry) ? .domain : nil
    }

    /// What the user typed or pasted, tidied: a pasted web address becomes its host, case is dropped.
    static func normalise(_ raw: String) -> String? {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let scheme = text.range(of: "://") {
            text = String(text[scheme.upperBound...])
            if let slash = text.firstIndex(of: "/") {
                text = String(text[..<slash])
            }
            if let at = text.lastIndex(of: "@") {
                text = String(text[text.index(after: at)...])
            }
            // host:port, but not an IPv6 address
            if text.filter({ $0 == ":" }).count == 1, let colon = text.lastIndex(of: ":") {
                text = String(text[..<colon])
            }
        }
        if text.hasPrefix("*.") {
            text = String(text.dropFirst(2))
        }
        if text.hasPrefix("[") && text.hasSuffix("]") {
            text = String(text.dropFirst().dropLast())
        }
        while text.hasSuffix(".") || text.hasPrefix(".") {
            if text.hasSuffix(".") { text.removeLast() } else { text.removeFirst() }
        }
        return kind(of: text) == nil ? nil : text
    }

    private static func isIPv4(_ text: String) -> Bool {
        var address = in_addr()
        return inet_pton(AF_INET, text, &address) == 1
    }

    private static func isIPv6(_ text: String) -> Bool {
        var address = in6_addr()
        return text.contains(":") && inet_pton(AF_INET6, text, &address) == 1
    }

    /// A name, or a bare ending such as "ir", which covers every name under it.
    private static func isDomain(_ text: String) -> Bool {
        guard !text.isEmpty, text.count <= 253 else { return false }
        let labels = text.split(separator: ".", omittingEmptySubsequences: false)
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyz0123456789-")
        for label in labels {
            guard !label.isEmpty, label.count <= 63, !label.hasPrefix("-"), !label.hasSuffix("-"),
                  label.unicodeScalars.allSatisfy({ allowed.contains($0) })
            else { return false }
        }
        // A name, not a number that failed to be an address
        return labels.last?.contains(where: { $0.isLetter }) ?? false
    }
}
