import Foundation

/// What goes around the VPN: sites and addresses the user listed, and a few ready-made choices.
///
/// This is the closest thing iOS allows to the desktop's excluded apps. Leaving single apps out of a VPN is only
/// possible on devices managed by an organisation, so here it is destinations that are excluded, not apps.
/// Saved by the app the moment it changes; read by the tunnel when it starts, so a change applies from the next
/// connection.
struct Exclusions: Codable, Equatable {
    /// Domains ("example.com", which covers its subdomains), addresses ("203.0.113.7") and ranges ("203.0.113.0/24").
    var entries: [String] = []
    /// Printers, the router's page, AirPlay: on unless the user turns it off.
    var localNetwork = true
    /// Every site whose name ends in .ir.
    var iranianSites = false

    static var fileURL: URL { Shared.container.appendingPathComponent("exclusions.json") }

    static func load() -> Exclusions {
        guard let data = try? Data(contentsOf: fileURL),
              let saved = try? JSONDecoder().decode(Exclusions.self, from: data)
        else { return Exclusions() }
        return saved
    }

    func save() {
        if let data = try? JSONEncoder().encode(self) {
            try? data.write(to: Self.fileURL, options: .atomic)
        }
    }

    /// How many things are excluded, for the count on Home.
    var count: Int {
        entries.count + (localNetwork ? 1 : 0) + (iranianSites ? 1 : 0)
    }

    enum Kind {
        case domain, address4, address6, range4, range6
    }

    /// What an entry is, or nil when it is none of the things that can be excluded.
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
        while text.hasSuffix(".") {
            text.removeLast()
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

    private static func isDomain(_ text: String) -> Bool {
        guard !text.isEmpty, text.count <= 253, text.contains(".") else { return false }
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

    // MARK: - For the tunnel

    /// The addresses and ranges, for the core's direct rule.
    var addresses: [String] {
        entries.filter { entry in
            guard let kind = Self.kind(of: entry) else { return false }
            return kind != .domain
        }
    }

    /// The domains as the core's routing rule writes them: the name and everything under it.
    var domainRules: [String] {
        var rules = entries.filter { Self.kind(of: $0) == .domain }.map { "domain:\($0)" }
        if iranianSites {
            rules.append("domain:ir")
        }
        return rules
    }

    /// IPv4 addresses and ranges as (address, mask), for the tunnel's excluded routes.
    var routes4: [(address: String, mask: String)] {
        entries.compactMap { entry -> (address: String, mask: String)? in
            switch Self.kind(of: entry) {
            case .address4:
                return (entry, "255.255.255.255")
            case .range4:
                let parts = entry.split(separator: "/")
                guard parts.count == 2, let prefix = Int(parts[1]) else { return nil }
                let bits: UInt32 = prefix == 0 ? 0 : ~UInt32(0) << UInt32(32 - prefix)
                let mask = "\(bits >> 24 & 255).\(bits >> 16 & 255).\(bits >> 8 & 255).\(bits & 255)"
                return (String(parts[0]), mask)
            default:
                return nil
            }
        }
    }

    /// IPv6 addresses and ranges as (address, prefix length).
    var routes6: [(address: String, prefix: Int)] {
        entries.compactMap { entry -> (address: String, prefix: Int)? in
            switch Self.kind(of: entry) {
            case .address6:
                return (entry, 128)
            case .range6:
                let parts = entry.split(separator: "/")
                guard parts.count == 2, let prefix = Int(parts[1]) else { return nil }
                return (String(parts[0]), prefix)
            default:
                return nil
            }
        }
    }
}
