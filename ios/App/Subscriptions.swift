import Foundation
import Network

/// A source of servers the app follows: it is asked again every so often, and its servers replace the ones it
/// gave before.
struct Subscription: Codable, Identifiable, Equatable {
    var id: String
    var name: String
    var url: String
    /// The same content at other addresses, asked when the first gives nothing.
    var mirrors: [String] = []
    var intervalMinutes: Int = Subscription.defaultIntervalMinutes
    var updatedAt: Date?
    /// Why the last update gave nothing; nil when it worked.
    var lastError: String?

    static let defaultIntervalMinutes = 120

    var isFeed: Bool { id == BuiltinFeed.id }
    var addresses: [String] { [url] + mirrors }

    var isDue: Bool {
        guard let updatedAt else { return true }
        return Date().timeIntervalSince(updatedAt) >= Double(intervalMinutes) * 60
    }
}

/// v2pher's own source of servers, the same one the desktop app follows (BuiltinFeed.cs there). It cannot be
/// edited or removed. It is the signed-in user's own list, fetched from the service with their token
/// (Service.feed); signed out, it has no servers. What is taken off it disappears at the next update.
///
/// It answers like a subscription: server links one per line. Lines that start with '#' are instructions to the
/// app rather than servers:
///   #v2pher-feed: 1                              the mark that this is the feed and not some error page
///   #profile-update-interval: 2                  how often the app asks again, in hours (0.5 is half an hour)
///   #profile-title: My servers                   the name the group has in the app
///   #v2pher-fragment: tlshello,100-200,10-20     TLS fragmenting for every server: packets, length, delay
///   #v2pher-fragment: off                        no fragmenting
/// One server gets its own fragment from its link: ...&fragment=tlshello,100-200,10-20#name
enum BuiltinFeed {
    static let id = "v2pher-feed"
    static let name = "v2pher"

    /// Minutes between updates until the feed itself says otherwise.
    static let defaultIntervalMinutes = 60

    static var fresh: Subscription {
        Subscription(
            id: id,
            name: name,
            url: Service.bases[0] + "/api/feed",
            mirrors: Service.bases.dropFirst().map { $0 + "/api/feed" },
            intervalMinutes: defaultIntervalMinutes
        )
    }
}

/// What a subscription answered, read.
struct SubscriptionBody {
    var links: [String] = []
    /// The '#' lines, by name, lower-cased.
    var directives: [String: String] = [:]

    init(_ raw: String) {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        // Base64 when it has no link in it as it stands and decodes to something that does
        if !text.contains("://"), let decoded = Self.base64(text) {
            text = decoded
        }
        for rawLine in text.components(separatedBy: .newlines) {
            let line = rawLine.trimmingCharacters(in: .whitespaces)
            if line.hasPrefix("#") {
                let rest = line.drop(while: { $0 == "#" }).trimmingCharacters(in: .whitespaces)
                guard let colon = rest.firstIndex(of: ":"), colon != rest.startIndex else { continue }
                let key = rest[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
                let value = rest[rest.index(after: colon)...].trimmingCharacters(in: .whitespaces)
                directives[key] = value
            } else if ShareLink.parse(line) != nil {
                links.append(line)
            }
        }
    }

    private static func base64(_ text: String) -> String? {
        var compact = text.components(separatedBy: .whitespacesAndNewlines).joined()
        compact = compact.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while compact.count % 4 != 0 {
            compact.append("=")
        }
        guard let data = Data(base64Encoded: compact) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    /// "#profile-update-interval: 2" is two hours. Between five minutes and thirty days.
    var intervalMinutes: Int? {
        guard let text = directives["profile-update-interval"], let hours = Double(text), hours > 0 else { return nil }
        return Int(min(max((hours * 60).rounded(), 5), 60 * 24 * 30))
    }

    var title: String? {
        guard let title = directives["profile-title"], !title.isEmpty, title.count <= 60 else { return nil }
        return title
    }

    enum FragmentOrder {
        case off
        case set(String)
    }

    /// "#v2pher-fragment: packets,length,delay", or "off". Nil when the feed says nothing about it, or nonsense.
    var fragment: FragmentOrder? {
        guard let value = directives["v2pher-fragment"]?.trimmingCharacters(in: .whitespaces) else { return nil }
        if value.lowercased() == "off" {
            return .off
        }
        let parts = value.split(separator: ",", omittingEmptySubsequences: false)
            .map { $0.trimmingCharacters(in: .whitespaces) }
        guard parts.count >= 3, parts.allSatisfy({ !$0.isEmpty && $0.count <= 40 }) else { return nil }
        return .set(parts.prefix(3).joined(separator: ","))
    }
}

/// Fetches what a subscription's address answers. First the ordinary way, which goes through the VPN when it is
/// on; then, when that gave nothing and the VPN is on, around the VPN over the phone's own connection.
enum SubscriptionFetch {
    static let limit = 2 * 1024 * 1024

    static var userAgent: String {
        let version = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0"
        // Panels pick the answer's format by the client's name; this asks for plain links, as the desktop app does
        return "v2rayN/7.15 v2pher-ios/\(version)"
    }

    /// The first non-empty answer among the addresses, or nil.
    static func body(of subscription: Subscription, vpnOn: Bool) async -> String? {
        for address in subscription.addresses {
            guard let url = URL(string: address.trimmingCharacters(in: .whitespaces)),
                  let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http"
            else { continue }
            if let text = await ordinary(url), !text.isEmpty {
                return text
            }
        }
        guard vpnOn else { return nil }
        for address in subscription.addresses {
            guard let url = URL(string: address.trimmingCharacters(in: .whitespaces)) else { continue }
            if let text = await DirectHTTP.get(url), !text.isEmpty {
                return text
            }
        }
        return nil
    }

    private static func ordinary(_ url: URL) async -> String? {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 12
        configuration.timeoutIntervalForResource = 20
        configuration.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        let session = URLSession(configuration: configuration)
        defer { session.finishTasksAndInvalidate() }

        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
              data.count <= limit
        else { return nil }
        let text = String(decoding: data, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        return text.isEmpty ? nil : text
    }
}
