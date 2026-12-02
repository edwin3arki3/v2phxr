import Foundation
import Network

/// One server, as the app keeps it.
struct Server: Codable, Identifiable, Equatable {
    var id = UUID()
    var name: String
    /// The share link, exactly as it was added. The core reads it when the tunnel starts.
    var link: String
    var scheme: String
    var host: String
    var port: Int
    /// Where traffic came out the last time this server was used ("DE"), when known.
    var country: String?
    /// The last measured time to reach the server, in milliseconds; -1 when it did not answer.
    var delay: Int?
    /// The subscription it came from; nil for a server added by hand.
    var subID: String?

    init?(link text: String) {
        guard let parsed = ShareLink.parse(text) else { return nil }
        link = text.trimmingCharacters(in: .whitespacesAndNewlines)
        name = parsed.name
        scheme = parsed.scheme
        host = parsed.host
        port = parsed.port
    }

    var flag: String? {
        Flag.inName(name) ?? Flag.of(countryCode: country)
    }

    var summary: String {
        "\(scheme) · \(host):\(port)"
    }
}

/// The servers, the subscriptions they came from, and which server the switch uses. Kept as one JSON file in the
/// shared container.
@MainActor
final class Store: ObservableObject {
    @Published private(set) var servers: [Server] = []
    @Published private(set) var subscriptions: [Subscription] = []
    @Published var selectedID: UUID?
    @Published private(set) var testing = false
    /// The subscriptions being asked right now.
    @Published private(set) var updating: Set<String> = []
    /// TLS fragmenting for every server ("packets,length,delay"), as the built-in feed set it; nil when off.
    @Published private(set) var fragment: String?

    private struct Saved: Codable {
        var servers: [Server]
        var selectedID: UUID?
        var subscriptions: [Subscription]?
        var fragment: String?
    }

    /// The signed-in user's token, for the built-in feed; nil when signed out. Set by the account.
    var feedToken: () -> String? = { nil }

    private var fileURL: URL { Shared.container.appendingPathComponent("servers.json") }

    init() {
        if let data = try? Data(contentsOf: fileURL), let saved = try? JSONDecoder().decode(Saved.self, from: data) {
            servers = saved.servers
            selectedID = saved.selectedID
            subscriptions = saved.subscriptions ?? []
            fragment = saved.fragment
        }
        ensureFeed()
    }

    var selected: Server? {
        servers.first { $0.id == selectedID } ?? servers.first
    }

    /// The servers added by hand, which belong to no subscription.
    var ownServers: [Server] {
        servers.filter { $0.subID == nil }
    }

    func servers(of subscription: Subscription) -> [Server] {
        servers.filter { $0.subID == subscription.id }
    }

    private func save() {
        let saved = Saved(servers: servers, selectedID: selectedID, subscriptions: subscriptions, fragment: fragment)
        if let data = try? JSONEncoder().encode(saved) {
            try? data.write(to: fileURL, options: .atomic)
        }
    }

    /// The built-in feed is always the first subscription and always points at this build's links.
    private func ensureFeed() {
        let fresh = BuiltinFeed.fresh
        if let index = subscriptions.firstIndex(where: { $0.isFeed }) {
            var feed = subscriptions.remove(at: index)
            feed.url = fresh.url
            feed.mirrors = fresh.mirrors
            if feed.intervalMinutes <= 0 {
                feed.intervalMinutes = fresh.intervalMinutes
            }
            subscriptions.insert(feed, at: 0)
        } else {
            subscriptions.insert(fresh, at: 0)
        }
    }

    // MARK: - Servers added by hand

    /// Adds every server link found in the text, one per line. Returns how many were new, and how many lines
    /// looked like links but were not understood.
    @discardableResult
    func add(text: String) -> (added: Int, refused: Int) {
        var added = 0
        var refused = 0
        for raw in text.components(separatedBy: .newlines) {
            let line = raw.trimmingCharacters(in: .whitespaces)
            guard line.contains("://"), !Self.isWebAddress(line) else { continue }
            guard let server = Server(link: line) else {
                refused += 1
                continue
            }
            if servers.contains(where: { $0.link == server.link && $0.subID == nil }) {
                continue
            }
            servers.append(server)
            added += 1
            if selectedID == nil {
                selectedID = server.id
            }
        }
        if added > 0 {
            save()
        }
        return (added, refused)
    }

    /// Only a server added by hand can be deleted: one from a subscription would be back at its next update.
    func remove(_ server: Server) {
        guard server.subID == nil else { return }
        servers.removeAll { $0.id == server.id }
        if selectedID == server.id {
            selectedID = servers.first?.id
        }
        save()
    }

    func select(_ server: Server) {
        selectedID = server.id
        save()
    }

    func setCountry(_ code: String, for id: UUID) {
        guard let index = servers.firstIndex(where: { $0.id == id }), servers[index].country != code else { return }
        servers[index].country = code
        save()
    }

    // MARK: - Subscriptions

    static func isWebAddress(_ text: String) -> Bool {
        let lower = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower.hasPrefix("https://") || lower.hasPrefix("http://")
    }

    /// Adds a subscription by its address and asks it at once. Returns the one added, or the one that already
    /// had this address.
    @discardableResult
    func addSubscription(address: String, vpnOn: Bool) async -> Subscription? {
        let trimmed = address.trimmingCharacters(in: .whitespacesAndNewlines)
        guard Self.isWebAddress(trimmed), let url = URL(string: trimmed), let host = url.host else { return nil }
        if let existing = subscriptions.first(where: { $0.addresses.contains(trimmed) }) {
            await update(existing.id, vpnOn: vpnOn)
            return subscriptions.first { $0.id == existing.id }
        }
        let subscription = Subscription(id: UUID().uuidString, name: host, url: trimmed)
        subscriptions.append(subscription)
        save()
        await update(subscription.id, vpnOn: vpnOn)
        return subscriptions.first { $0.id == subscription.id }
    }

    /// Removes a subscription and its servers. The built-in feed stays.
    func removeSubscription(_ subscription: Subscription) {
        guard !subscription.isFeed else { return }
        subscriptions.removeAll { $0.id == subscription.id }
        servers.removeAll { $0.subID == subscription.id }
        if !servers.contains(where: { $0.id == selectedID }) {
            selectedID = servers.first?.id
        }
        save()
    }

    /// Asks every subscription whose time has come.
    func updateDue(vpnOn: Bool) async {
        for subscription in subscriptions where subscription.isDue {
            await update(subscription.id, vpnOn: vpnOn)
        }
    }

    /// Takes the built-in feed's servers away, as when the user signs out. The next update starts from nothing.
    func clearFeed() {
        guard let index = subscriptions.firstIndex(where: { $0.isFeed }) else { return }
        let had = servers.contains { $0.subID == BuiltinFeed.id }
        guard had || subscriptions[index].updatedAt != nil || fragment != nil else { return }
        replaceServers(of: BuiltinFeed.id, with: [])
        if !servers.contains(where: { $0.id == selectedID }) {
            selectedID = servers.first?.id
        }
        subscriptions[index].updatedAt = nil
        subscriptions[index].lastError = nil
        subscriptions[index].name = BuiltinFeed.name
        fragment = nil
        save()
    }

    /// True when the server came from the built-in feed.
    func isFeedServer(_ server: Server) -> Bool {
        server.subID == BuiltinFeed.id
    }

    /// Asks every subscription now.
    func updateAll(vpnOn: Bool) async {
        for subscription in subscriptions {
            await update(subscription.id, vpnOn: vpnOn)
        }
    }

    /// Asks one subscription now. Its servers are replaced by what it answers; when it answers nothing, the ones
    /// it gave before are kept.
    func update(_ id: String, vpnOn: Bool) async {
        guard !updating.contains(id), let subscription = subscriptions.first(where: { $0.id == id }) else { return }
        updating.insert(id)
        defer { updating.remove(id) }

        let answer: String?
        if subscription.isFeed {
            // The feed is the signed-in user's own list. Signed out there is nothing to ask, and nothing to keep.
            guard let token = feedToken(), !token.isEmpty else {
                clearFeed()
                return
            }
            answer = await Service.feed(token: token, vpnOn: vpnOn)
        } else {
            answer = await SubscriptionFetch.body(of: subscription, vpnOn: vpnOn)
        }
        guard let index = subscriptions.firstIndex(where: { $0.id == id }) else { return }

        guard let text = answer else {
            // Not marked as updated, so it is asked again at the next round
            subscriptions[index].lastError = "No answer"
            save()
            return
        }

        let body = SubscriptionBody(text)
        // What a subscription says about itself is followed before its servers are read. How often to update is
        // taken from any subscription; the name and the fragment setting only from the app's own feed, the only
        // one trusted to change how the app behaves.
        if let minutes = body.intervalMinutes {
            subscriptions[index].intervalMinutes = minutes
        }
        if subscription.isFeed {
            if let title = body.title {
                subscriptions[index].name = title
            }
            if let order = body.fragment {
                switch order {
                case .off:
                    fragment = nil
                case .set(let value):
                    fragment = value
                }
            }
        }
        subscriptions[index].updatedAt = Date()

        if body.links.isEmpty {
            // The app's own feed may be emptied on purpose, and then its servers go: it says so by still carrying
            // its instructions. Anything else that answers without servers is more likely broken than emptied,
            // and keeps what it had.
            if subscription.isFeed, !body.directives.isEmpty {
                replaceServers(of: id, with: [])
                subscriptions[index].lastError = nil
            } else {
                subscriptions[index].lastError = "Answered, but with no servers"
            }
            save()
            return
        }

        subscriptions[index].lastError = nil
        replaceServers(of: id, with: body.links)
        save()
    }

    private func replaceServers(of id: String, with links: [String]) {
        let old = servers.filter { $0.subID == id }
        let chosenLink = old.first { $0.id == selectedID }?.link
        var fresh: [Server] = []
        for link in links {
            guard var server = Server(link: link) else { continue }
            if fresh.contains(where: { $0.link == server.link }) {
                continue
            }
            server.subID = id
            // A server that is still there keeps what was learned about it
            if let before = old.first(where: { $0.link == server.link }) {
                server.id = before.id
                server.country = before.country
                server.delay = before.delay
            }
            fresh.append(server)
        }
        servers.removeAll { $0.subID == id }
        servers.append(contentsOf: fresh)
        if let chosenLink, !fresh.contains(where: { $0.link == chosenLink }) {
            // The chosen server was taken off: the first of what is left is chosen instead
            selectedID = fresh.first?.id ?? servers.first?.id
        } else if selectedID == nil {
            selectedID = servers.first?.id
        }
    }

    // MARK: - Delay

    /// Measures how long each server takes to accept a connection. With the VPN on these connections would go
    /// through it and say nothing about the servers, so the caller only asks while it is off.
    func testAll() async {
        guard !testing else { return }
        testing = true
        defer { testing = false }
        let targets = servers
        await withTaskGroup(of: (UUID, Int).self) { group in
            for server in targets {
                group.addTask {
                    (server.id, await Reach.time(host: server.host, port: server.port))
                }
            }
            for await (id, delay) in group {
                if let index = servers.firstIndex(where: { $0.id == id }) {
                    servers[index].delay = delay
                }
            }
        }
        save()
    }
}

/// How long a TCP connection to a server takes: a plain reachability measure, not a test of the proxy itself.
enum Reach {
    static func time(host: String, port: Int, timeout: TimeInterval = 4) async -> Int {
        guard let endpointPort = NWEndpoint.Port(rawValue: UInt16(clamping: port)) else { return -1 }
        let connection = NWConnection(host: NWEndpoint.Host(host), port: endpointPort, using: .tcp)
        let started = Date()
        let once = Once()

        return await withCheckedContinuation { (continuation: CheckedContinuation<Int, Never>) in
            let finish: (Int) -> Void = { value in
                guard once.first() else { return }
                connection.cancel()
                continuation.resume(returning: value)
            }
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    finish(max(1, Int(Date().timeIntervalSince(started) * 1000)))
                case .failed, .cancelled:
                    finish(-1)
                default:
                    break
                }
            }
            connection.start(queue: .global(qos: .utility))
            DispatchQueue.global(qos: .utility).asyncAfter(deadline: .now() + timeout) {
                finish(-1)
            }
        }
    }

    private final class Once: @unchecked Sendable {
        private let lock = NSLock()
        private var done = false

        func first() -> Bool {
            lock.lock()
            defer { lock.unlock() }
            if done { return false }
            done = true
            return true
        }
    }
}
