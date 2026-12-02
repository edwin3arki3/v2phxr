import Foundation
import Network

/// The v2pher service: accounts, the per-user feed, usage reports. The same one the desktop app talks to
/// (AccountManager.cs and BuiltinFeed.cs there). It is reached at two addresses; these two host names are the only
/// ones in the app.
enum Service {
    /// Tried in order.
    static let bases = [
        "https://v2phxr.chaparaty.ir",
        "https://v2phxr.cairnai.de",
    ]

    static let platform = "iOS"

    /// The app's version, numbers only: "0.1.0".
    static var appVersion: String {
        let text = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0"
        let kept = text.prefix { $0.isNumber || $0 == "." }
        return kept.isEmpty ? "0" : String(kept)
    }

    struct Answer {
        /// The HTTP status; 0 when the service could not be reached at either address.
        var status: Int
        var json: [String: Any]

        var message: String? {
            let text = json["message"] as? String
            return (text?.isEmpty ?? true) ? nil : text
        }
    }

    /// One call to /api/<route>. Each address is tried the ordinary way, which goes through the VPN when it is on,
    /// and then, with the VPN on, around it. Only a JSON object counts as the service answering: a CDN's error
    /// page or a 5xx means the next address.
    static func send(_ method: String, _ route: String, body: [String: Any]? = nil, token: String? = nil, vpnOn: Bool) async -> Answer {
        let payload = body.flatMap { try? JSONSerialization.data(withJSONObject: $0) }
        for base in bases {
            guard let url = URL(string: "\(base)/api/\(route)") else { continue }
            var ways: [Bool] = [false]
            if vpnOn {
                ways.append(true)
            }
            for direct in ways {
                guard let raw = await request(method, url, body: payload, token: token, direct: direct),
                      raw.status < 500,
                      let json = try? JSONSerialization.jsonObject(with: raw.body) as? [String: Any]
                else { continue }
                return Answer(status: raw.status, json: json)
            }
        }
        return Answer(status: 0, json: [:])
    }

    /// The signed-in user's feed: subscription text that starts with "#v2pher-feed:". Nil when the service did not
    /// answer with one.
    static func feed(token: String, vpnOn: Bool) async -> String? {
        for base in bases {
            guard let url = URL(string: "\(base)/api/feed") else { continue }
            var ways: [Bool] = [false]
            if vpnOn {
                ways.append(true)
            }
            for direct in ways {
                guard let raw = await request("GET", url, body: nil, token: token, direct: direct), raw.status == 200 else {
                    continue
                }
                let text = String(decoding: raw.body, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                if text.hasPrefix("#v2pher-feed:") {
                    return text
                }
            }
        }
        return nil
    }

    private static func headers(token: String?, hasBody: Bool) -> [(String, String)] {
        var list = [
            ("X-V2pher-Version", appVersion),
            ("X-V2pher-Platform", platform),
            ("Accept", "*/*"),
        ]
        if let token, !token.isEmpty {
            list.append(("Authorization", "Bearer \(token)"))
        }
        if hasBody {
            list.append(("Content-Type", "application/json"))
        }
        return list
    }

    private static func request(_ method: String, _ url: URL, body: Data?, token: String?, direct: Bool) async -> (status: Int, body: Data)? {
        let fields = headers(token: token, hasBody: body != nil)
        if direct {
            return await DirectHTTP.request(method, url, headers: fields, body: body)
        }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 15
        configuration.timeoutIntervalForResource = 20
        configuration.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        configuration.httpCookieStorage = nil
        let session = URLSession(configuration: configuration)
        defer { session.finishTasksAndInvalidate() }

        var request = URLRequest(url: url)
        request.httpMethod = method
        request.httpBody = body
        for (name, value) in fields {
            request.setValue(value, forHTTPHeaderField: name)
        }
        guard let (data, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse,
              data.count <= SubscriptionFetch.limit
        else { return nil }
        return (http.statusCode, data)
    }
}

/// One HTTP request that does not use the VPN: its connection is forbidden the tunnel's interface, so it leaves
/// over Wi-Fi or mobile data even while the VPN is on. Small on purpose: no redirects, no keep-alive.
enum DirectHTTP {
    static func get(_ url: URL) async -> String? {
        let fields = [("User-Agent", SubscriptionFetch.userAgent), ("Accept", "*/*")]
        guard let answer = await request("GET", url, headers: fields, body: nil), answer.status == 200 else { return nil }
        let text = String(decoding: answer.body, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        return text.isEmpty ? nil : text
    }

    static func request(
        _ method: String,
        _ url: URL,
        headers: [(String, String)],
        body: Data?,
        timeout: TimeInterval = 15
    ) async -> (status: Int, body: Data)? {
        guard let host = url.host, let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http" else {
            return nil
        }
        let tls = scheme == "https"
        let portNumber = UInt16(clamping: url.port ?? (tls ? 443 : 80))
        guard let port = NWEndpoint.Port(rawValue: portNumber) else { return nil }

        let parameters: NWParameters = tls ? .tls : .tcp
        // A VPN's interface is of the type "other"
        parameters.prohibitedInterfaceTypes = [.other]
        let connection = NWConnection(host: NWEndpoint.Host(host), port: port, using: parameters)

        var path = url.path.isEmpty ? "/" : url.path
        if let query = url.query, !query.isEmpty {
            path += "?" + query
        }
        var head = "\(method) \(path) HTTP/1.1\r\nHost: \(url.port == nil ? host : "\(host):\(portNumber)")\r\n"
        for (name, value) in headers {
            // A header value never carries a line break
            let clean = value.replacingOccurrences(of: "\r", with: "").replacingOccurrences(of: "\n", with: "")
            head += "\(name): \(clean)\r\n"
        }
        if let body {
            head += "Content-Length: \(body.count)\r\n"
        }
        head += "Accept-Encoding: identity\r\nConnection: close\r\n\r\n"
        var message = Data(head.utf8)
        if let body {
            message.append(body)
        }

        let box = Box()
        return await withCheckedContinuation { (continuation: CheckedContinuation<(status: Int, body: Data)?, Never>) in
            let finish: ((status: Int, body: Data)?) -> Void = { value in
                guard box.first() else { return }
                connection.cancel()
                continuation.resume(returning: value)
            }

            func receive() {
                connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { data, _, complete, error in
                    if let data {
                        box.append(data)
                    }
                    if box.count > SubscriptionFetch.limit {
                        finish(nil)
                    } else if complete || error != nil {
                        finish(Self.read(box.data))
                    } else {
                        receive()
                    }
                }
            }

            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    connection.send(content: message, completion: .contentProcessed { error in
                        if error != nil {
                            finish(nil)
                        } else {
                            receive()
                        }
                    })
                case .failed, .cancelled, .waiting:
                    // "waiting" here means there is no way out other than the tunnel
                    finish(nil)
                default:
                    break
                }
            }
            connection.start(queue: .global(qos: .utility))
            DispatchQueue.global(qos: .utility).asyncAfter(deadline: .now() + timeout) {
                finish(nil)
            }
        }
    }

    /// The status and body of an HTTP/1.1 answer, chunked or not.
    static func read(_ answer: Data) -> (status: Int, body: Data)? {
        let separator = Data("\r\n\r\n".utf8)
        guard let split = answer.range(of: separator) else { return nil }
        let headText = String(decoding: answer[answer.startIndex..<split.lowerBound], as: UTF8.self)
        let lines = headText.components(separatedBy: "\r\n")
        let first = lines.first?.split(separator: " ") ?? []
        guard first.count >= 2, let status = Int(first[1]) else { return nil }

        var chunked = false
        for line in lines.dropFirst() {
            let lower = line.lowercased()
            if lower.hasPrefix("transfer-encoding:"), lower.contains("chunked") {
                chunked = true
            }
        }
        var body = Data(answer[split.upperBound...])
        if chunked {
            guard let joined = unchunk(body) else { return nil }
            body = joined
        }
        return (status, body)
    }

    private static func unchunk(_ data: Data) -> Data? {
        let bytes = [UInt8](data)
        var out = Data()
        var index = 0
        while index < bytes.count {
            // The size line, in hexadecimal, up to CRLF
            var lineEnd = index
            while lineEnd + 1 < bytes.count, !(bytes[lineEnd] == 13 && bytes[lineEnd + 1] == 10) {
                lineEnd += 1
            }
            guard lineEnd + 1 < bytes.count else { return nil }
            let sizeText = String(decoding: bytes[index..<lineEnd], as: UTF8.self)
                .split(separator: ";").first.map { $0.trimmingCharacters(in: .whitespaces) } ?? ""
            guard let size = Int(sizeText, radix: 16) else { return nil }
            index = lineEnd + 2
            if size == 0 {
                return out
            }
            guard index + size <= bytes.count else { return nil }
            out.append(contentsOf: bytes[index..<(index + size)])
            index += size + 2
        }
        return out
    }

    private final class Box: @unchecked Sendable {
        private let lock = NSLock()
        private var done = false
        private var buffer = Data()

        func first() -> Bool {
            lock.lock()
            defer { lock.unlock() }
            if done { return false }
            done = true
            return true
        }

        func append(_ more: Data) {
            lock.lock()
            buffer.append(more)
            lock.unlock()
        }

        var count: Int {
            lock.lock()
            defer { lock.unlock() }
            return buffer.count
        }

        var data: Data {
            lock.lock()
            defer { lock.unlock() }
            return buffer
        }
    }
}
