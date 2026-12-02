import Foundation

/// What the app and its tunnel extension have in common: where they keep the files they pass to each other.
/// Both live in the App Group container; the group's name follows the app's bundle id, so a build under another
/// bundle id needs no change here.
enum Shared {
    static let appBundleID: String = {
        let id = Bundle.main.bundleIdentifier ?? "com.v2pher.app"
        let suffix = ".tunnel"
        return id.hasSuffix(suffix) ? String(id.dropLast(suffix.count)) : id
    }()

    static var tunnelBundleID: String { appBundleID + ".tunnel" }
    static var groupID: String { "group." + appBundleID }

    static let container: URL = {
        if let url = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: groupID) {
            return url
        }
        // Without the group (a build signed without it) each side falls back to its own folder: the app still
        // opens, but the tunnel will not find what to connect to and says so.
        return FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }()

    /// The server the switch connects to, written by the app, read by the tunnel when it starts.
    static var requestURL: URL { container.appendingPathComponent("request.json") }
    /// What the tunnel itself says while it starts and stops.
    static var tunnelLogURL: URL { container.appendingPathComponent("tunnel.log") }
    /// What Xray says (warnings and errors).
    static var coreLogURL: URL { container.appendingPathComponent("core.log") }
    /// Why the last start failed, in one sentence; empty when it did not.
    static var lastErrorURL: URL { container.appendingPathComponent("last-error.txt") }
}

/// What the app hands to the tunnel.
struct TunnelRequest: Codable {
    /// The server's share link, as it was added.
    var link: String
    var name: String
    /// The app-wide fragment setting ("packets,length,delay"), nil when off. A link's own `fragment=` goes first.
    var fragment: String?
}

/// Lines appended to a file in the shared container, so the Logs tab can show what the tunnel did.
enum SharedLog {
    private static let queue = DispatchQueue(label: "v2pher.log")
    private static let stamp: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "HH:mm:ss"
        return formatter
    }()

    static func write(_ text: String, to url: URL = Shared.tunnelLogURL) {
        let line = "\(stamp.string(from: Date())) \(text)\n"
        queue.async {
            guard let data = line.data(using: .utf8) else { return }
            if let handle = try? FileHandle(forWritingTo: url) {
                defer { try? handle.close() }
                _ = try? handle.seekToEnd()
                try? handle.write(contentsOf: data)
            } else {
                try? data.write(to: url)
            }
        }
    }

    static func reset(_ url: URL) {
        queue.sync {
            try? Data().write(to: url)
        }
    }
}
