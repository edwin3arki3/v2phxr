import Foundation

/// A server share link taken apart just far enough to show it and to find its address. The link itself is turned
/// into an Xray outbound by the core (libXray) when the tunnel starts, so the app never has to keep up with every
/// field a link can carry.
struct ShareLink {
    static let schemes: Set<String> = ["vless", "trojan", "vmess", "ss", "socks", "hysteria2", "hy2"]

    var scheme: String
    var user: String
    var host: String
    var port: Int
    var query: [String: String]
    var name: String

    /// scheme://user@host:port?query#name. Returns nil for anything else, including the old vmess://base64 form,
    /// which the core does not read.
    static func parse(_ text: String) -> ShareLink? {
        let line = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let schemeEnd = line.range(of: "://") else { return nil }
        let scheme = line[line.startIndex..<schemeEnd.lowerBound].lowercased()
        guard schemes.contains(scheme) else { return nil }

        var rest = String(line[schemeEnd.upperBound...])
        var name = ""
        if let hash = rest.firstIndex(of: "#") {
            name = String(rest[rest.index(after: hash)...])
            rest = String(rest[..<hash])
        }
        var queryText = ""
        if let mark = rest.firstIndex(of: "?") {
            queryText = String(rest[rest.index(after: mark)...])
            rest = String(rest[..<mark])
        }
        var user = ""
        if let at = rest.lastIndex(of: "@") {
            user = String(rest[..<at])
            rest = String(rest[rest.index(after: at)...])
        }
        if let slash = rest.firstIndex(of: "/") {
            rest = String(rest[..<slash])
        }

        var host = rest
        var portText = ""
        if rest.hasPrefix("[") {
            // [IPv6]:port
            guard let close = rest.firstIndex(of: "]") else { return nil }
            host = String(rest[rest.index(after: rest.startIndex)..<close])
            let after = rest[rest.index(after: close)...]
            if after.hasPrefix(":") {
                portText = String(after.dropFirst())
            }
        } else if let colon = rest.lastIndex(of: ":") {
            host = String(rest[..<colon])
            portText = String(rest[rest.index(after: colon)...])
        }
        // A list or a range of ports (hysteria2) shows as its first one
        let firstPort = portText.split(whereSeparator: { $0 == "," || $0 == "-" }).first.map(String.init) ?? ""
        let port = Int(firstPort) ?? 443
        guard !host.isEmpty, host.count <= 253, port > 0, port < 65536 else { return nil }

        var query: [String: String] = [:]
        for pair in queryText.split(separator: "&") {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            let key = String(parts[0])
            let value = parts.count > 1 ? String(parts[1]) : ""
            query[key] = value.replacingOccurrences(of: "+", with: "%20").removingPercentEncoding ?? value
        }

        let shown = (name.removingPercentEncoding ?? name).trimmingCharacters(in: .whitespacesAndNewlines)
        return ShareLink(
            scheme: scheme,
            user: user,
            host: host,
            port: port,
            query: query,
            name: shown.isEmpty ? host : shown
        )
    }

    /// tls, reality or none, as the link says; trojan is TLS unless it says otherwise.
    var security: String {
        if let value = query["security"], !value.isEmpty {
            return value.lowercased()
        }
        return scheme == "trojan" || scheme == "hysteria2" || scheme == "hy2" ? "tls" : "none"
    }

    /// True when the address is a number already and needs no lookup.
    var hostIsAddress: Bool {
        var v4 = in_addr()
        var v6 = in6_addr()
        return inet_pton(AF_INET, host, &v4) == 1 || inet_pton(AF_INET6, host, &v6) == 1
    }
}

/// TLS fragmenting, written the short way the desktop app reads it: "packets,length,delay", for example
/// "tlshello,100-200,10-20". Several lengths or delays are separated by '|'. It becomes one mask of an Xray
/// outbound's finalmask. The same rules as FragmentToFinalmask in the desktop app's BaseFmt.cs.
enum Fragment {
    private static func matches(_ text: String, allowed: String, max: Int) -> Bool {
        guard !text.isEmpty, text.count <= max else { return false }
        let set = CharacterSet(charactersIn: allowed)
        return text.unicodeScalars.allSatisfy { set.contains($0) }
    }

    /// The fragment mask, or nil when the value is not a fragment setting.
    static func mask(_ value: String?, security: String) -> [String: Any]? {
        guard let value, !value.isEmpty else { return nil }
        let parts = value.split(separator: ",", omittingEmptySubsequences: false)
            .map { $0.trimmingCharacters(in: .whitespaces) }
        let letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-"
        guard parts.count == 3,
              matches(parts[0], allowed: letters, max: 20),
              matches(parts[1], allowed: "0123456789|-", max: 40),
              matches(parts[2], allowed: "0123456789|-", max: 40)
        else { return nil }

        var packets = parts[0]
        // Xray's tlshello fragment does not work with REALITY
        if security == "reality" && packets == "tlshello" {
            packets = "1-3"
        }
        let lengths = parts[1].split(separator: "|").map(String.init)
        let delays = parts[2].split(separator: "|").map(String.init)
        guard let length = lengths.first, let delay = delays.first else { return nil }

        return [
            "type": "fragment",
            "settings": [
                "packets": packets,
                "lengths": lengths,
                "delays": delays,
                "length": length,
                "delay": delay,
            ] as [String: Any],
        ]
    }
}
