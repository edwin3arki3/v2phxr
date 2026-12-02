import Combine
import Foundation
import Security

/// The token, kept in the Keychain.
enum TokenStore {
    private static let service = "v2pher.account"
    private static let account = "token"

    private static var query: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
    }

    static func read() -> String? {
        var find = query
        find[kSecReturnData as String] = true
        find[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(find as CFDictionary, &item) == errSecSuccess, let data = item as? Data else {
            return nil
        }
        let text = String(decoding: data, as: UTF8.self)
        return text.isEmpty ? nil : text
    }

    static func write(_ token: String) {
        SecItemDelete(query as CFDictionary)
        var add = query
        add[kSecValueData as String] = Data(token.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    static func delete() {
        SecItemDelete(query as CFDictionary)
    }
}

/// The account: v2pher is usable only signed in, with an account the operator created or approved. The same rules
/// as the desktop app's AccountManager.cs.
///
/// At start the last known state is used, so a signed-in user works offline. Then the service is asked, at start
/// and every twenty minutes: signed out or blocked there means signed out here, with the VPN stopped and the
/// feed's servers gone; a required version newer than this one leaves only the update screen.
@MainActor
final class Account: ObservableObject {
    enum State: Equatable {
        case signedOut, signedIn, updateRequired
    }

    @Published private(set) var state: State
    /// What the sign-in screen says on top: why the user was signed out, for instance.
    @Published private(set) var message = ""
    @Published private(set) var username: String
    @Published private(set) var signupOpen: Bool
    @Published private(set) var requiredVersion: String
    @Published private(set) var busy = false

    private let store: Store
    private let vpn: VPN
    private let session: Session
    private var token: String?
    private var loop: Task<Void, Never>?
    private var watch: AnyCancellable?
    private let defaults = UserDefaults.standard

    init(store: Store, vpn: VPN, session: Session) {
        self.store = store
        self.vpn = vpn
        self.session = session
        let saved = UserDefaults.standard
        let token = TokenStore.read()
        self.token = token
        username = saved.string(forKey: "accountUser") ?? ""
        requiredVersion = saved.string(forKey: "requiredVersion") ?? ""
        signupOpen = saved.object(forKey: "signupOpen") as? Bool ?? true
        if Self.isTooOld(saved.string(forKey: "requiredVersion")) {
            state = .updateRequired
        } else {
            state = token == nil ? .signedOut : .signedIn
        }
        store.feedToken = { [weak self] in
            guard let self, self.state == .signedIn else { return nil }
            return self.token
        }
        if state != .signedIn {
            store.clearFeed()
            Self.forgetServer()
        }
        // The traffic of a connection is noted as it ends, before its counters are gone
        watch = vpn.$phase.removeDuplicates().sink { [weak self] _ in
            Task { @MainActor in self?.sample() }
        }
        loop = Task { [weak self] in
            var round = 0
            while !Task.isCancelled {
                guard let self else { return }
                if round % 10 == 0 {
                    await self.check()
                }
                self.sample()
                await self.reportUsage()
                round += 1
                try? await Task.sleep(nanoseconds: 120 * 1_000_000_000)
            }
        }
    }

    /// Where the update is, when the service gave a safe link.
    var downloadURL: URL? {
        guard let text = defaults.string(forKey: "downloadUrl"), text.hasPrefix("https://") else { return nil }
        return URL(string: text)
    }

    private var vpnOn: Bool { vpn.phase == .on }

    // MARK: - Asking the service

    /// Asks the service where this app stands: /api/me when signed in, /api/version when not.
    func check() async {
        let token = self.token
        let answer = await Service.send("GET", token == nil ? "version" : "me", token: token, vpnOn: vpnOn)
        guard answer.status != 0 else { return }
        readVersion(answer.json)
        if Self.isTooOld(requiredVersion) {
            set(.updateRequired, "")
            stopEverything()
            return
        }
        guard token != nil else {
            set(.signedOut, state == .signedOut ? message : "")
            return
        }
        if answer.status == 200 {
            let was = state
            set(.signedIn, "")
            if was != .signedIn {
                await store.update(BuiltinFeed.id, vpnOn: vpnOn)
            }
        } else if answer.status == 401 || answer.status == 403 {
            drop(answer.status == 403 ? "This account has been blocked." : "You have been signed out. Sign in again.")
            let version = await Service.send("GET", "version", vpnOn: vpnOn)
            if version.status == 200 {
                readVersion(version.json)
                if Self.isTooOld(requiredVersion) {
                    set(.updateRequired, "")
                }
            }
        }
    }

    /// Signs in. Returns what went wrong, or nil.
    func signIn(username: String, password: String) async -> String? {
        busy = true
        defer { busy = false }
        let name = username.trimmingCharacters(in: .whitespacesAndNewlines)
        let answer = await Service.send("POST", "login", body: ["username": name, "password": password], vpnOn: vpnOn)
        if answer.status == 0 {
            return "The service cannot be reached. Check your connection and try again."
        }
        guard answer.status == 200, let token = answer.json["token"] as? String, !token.isEmpty else {
            return answer.message ?? "Signing in did not work. Try again."
        }
        TokenStore.write(token)
        self.token = token
        self.username = (answer.json["username"] as? String) ?? name
        defaults.set(self.username, forKey: "accountUser")
        readVersion(answer.json)
        if Self.isTooOld(requiredVersion) {
            set(.updateRequired, "")
            return nil
        }
        pending = [:]
        lastSample = nil
        set(.signedIn, "")
        await store.update(BuiltinFeed.id, vpnOn: vpnOn)
        return nil
    }

    /// Asks the operator for an account. Returns whether the request was taken, and what to tell the user.
    func requestAccess(username: String, password: String) async -> (ok: Bool, message: String) {
        busy = true
        defer { busy = false }
        let name = username.trimmingCharacters(in: .whitespacesAndNewlines)
        let answer = await Service.send("POST", "signup", body: ["username": name, "password": password], vpnOn: vpnOn)
        if answer.status == 0 {
            return (false, "The service cannot be reached. Check your connection and try again.")
        }
        if answer.status == 200 {
            return (true, "Your request was sent. You can sign in with this username and password once it is approved.")
        }
        return (false, answer.message ?? "The request could not be sent. Try again.")
    }

    func signOut() async {
        sample()
        await reportUsage()
        if let token {
            _ = await Service.send("POST", "logout", body: [:], token: token, vpnOn: vpnOn)
        }
        drop("")
    }

    // MARK: - State

    private func set(_ state: State, _ message: String) {
        if self.state != state {
            self.state = state
        }
        if self.message != message {
            self.message = message
        }
    }

    /// Signed out: no token, no VPN, no servers from the feed.
    private func drop(_ message: String) {
        TokenStore.delete()
        token = nil
        pending = [:]
        lastSample = nil
        set(.signedOut, message)
        stopEverything()
    }

    private func stopEverything() {
        if vpn.phase != .off {
            vpn.disconnect()
        }
        // Without this the VPN could still be started from the Settings app with the last server
        Self.forgetServer()
        store.clearFeed()
    }

    private static func forgetServer() {
        try? FileManager.default.removeItem(at: Shared.requestURL)
    }

    private func readVersion(_ json: [String: Any]) {
        guard let required = json["required_version"] as? String else { return }
        requiredVersion = required
        defaults.set(required, forKey: "requiredVersion")
        defaults.set((json["download_url"] as? String) ?? "", forKey: "downloadUrl")
        signupOpen = (json["signup_open"] as? Bool) ?? true
        defaults.set(signupOpen, forKey: "signupOpen")
    }

    /// True when the service requires a newer version than this one. Versions are compared number by number.
    static func isTooOld(_ required: String?) -> Bool {
        guard let required, !required.isEmpty else { return false }
        let needed = required.split(separator: ".").map { Int($0) }
        let mine = Service.appVersion.split(separator: ".").map { Int($0) }
        guard !needed.isEmpty, !needed.contains(nil), !mine.contains(nil) else { return false }
        for index in 0..<max(needed.count, mine.count) {
            let a = index < mine.count ? (mine[index] ?? 0) : 0
            let b = index < needed.count ? (needed[index] ?? 0) : 0
            if a != b {
                return a < b
            }
        }
        return false
    }

    // MARK: - Usage

    private struct Usage {
        var location = ""
        var seconds = 0
        var up: UInt64 = 0
        var down: UInt64 = 0
    }

    /// Where the counters of the current connection stood when they were last looked at. Kept across launches,
    /// because the VPN goes on while the app is closed and its counters go on with it.
    private struct Sample: Codable {
        var since: Date
        var at: Date
        var up: UInt64
        var down: UInt64
    }

    /// What has been used since the last report, by the name it is reported under.
    private var pending: [String: Usage] = [:]

    private var lastSample: Sample? {
        get {
            guard let data = defaults.data(forKey: "usageSample") else { return nil }
            return try? JSONDecoder().decode(Sample.self, from: data)
        }
        set {
            if let newValue, let data = try? JSONEncoder().encode(newValue) {
                defaults.set(data, forKey: "usageSample")
            } else {
                defaults.removeObject(forKey: "usageSample")
            }
        }
    }

    /// Adds what the current connection has used since it was last looked at.
    private func sample() {
        guard state == .signedIn, vpn.phase == .on, let since = vpn.connectedSince, let server = store.selected else {
            return
        }
        let now = Date()
        let up = vpn.up
        let down = vpn.down
        var from = Sample(since: since, at: since, up: 0, down: 0)
        if let last = lastSample, abs(last.since.timeIntervalSince(since)) < 1, up >= last.up, down >= last.down {
            from = last
        }
        // Feed servers are reported by name; the user's own are one line
        let name = store.isFeedServer(server) ? server.name : "Own servers"
        var usage = pending[name] ?? Usage()
        usage.seconds += max(0, Int(now.timeIntervalSince(from.at)))
        usage.up += up - from.up
        usage.down += down - from.down
        if let place = session.exit?.countryName, !place.isEmpty {
            usage.location = place
        }
        pending[name] = usage
        lastSample = Sample(since: since, at: now, up: up, down: down)
    }

    /// Tells the operator what was used since the last report: time, traffic, and through which server.
    private func reportUsage() async {
        guard state == .signedIn, let token else { return }
        let sending = pending.filter { $0.value.seconds > 0 || $0.value.up > 0 || $0.value.down > 0 }
        guard !sending.isEmpty else { return }
        let servers: [[String: Any]] = sending.map { name, usage in
            [
                "name": name,
                "location": usage.location,
                "seconds": usage.seconds,
                "up": usage.up,
                "down": usage.down,
            ]
        }
        pending = [:]
        let answer = await Service.send("POST", "stats", body: ["servers": servers], token: token, vpnOn: vpnOn)
        if answer.status == 200 {
            return
        }
        // Not taken: kept for the next report, together with what was used meanwhile
        for (name, usage) in sending {
            var total = pending[name] ?? Usage()
            total.seconds += usage.seconds
            total.up += usage.up
            total.down += usage.down
            if total.location.isEmpty {
                total.location = usage.location
            }
            pending[name] = total
        }
        if answer.status == 401 || answer.status == 403 {
            await check()
        }
    }
}
