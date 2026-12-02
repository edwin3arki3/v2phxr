import Foundation
import LibXray

/// The core: Xray, through libXray's one entry point. A request and its answer are JSON.
enum XrayCore {
    struct Answer {
        var ok: Bool
        var data: Any?
        var error: String
    }

    static func invoke(_ method: String, payload: [String: Any]? = nil) -> Answer {
        var request: [String: Any] = ["apiVersion": 3, "method": method]
        if let payload {
            request["payload"] = payload
        }
        guard let body = try? JSONSerialization.data(withJSONObject: request),
              let text = String(data: body, encoding: .utf8),
              let cRequest = strdup(text)
        else {
            return Answer(ok: false, data: nil, error: "The request to the core could not be written.")
        }
        defer { free(cRequest) }

        guard let cAnswer = CGoInvoke(cRequest) else {
            return Answer(ok: false, data: nil, error: "The core gave no answer.")
        }
        defer { CGoFree(cAnswer) }

        let answerText = String(cString: cAnswer)
        guard let answerData = answerText.data(using: .utf8),
              let answer = try? JSONSerialization.jsonObject(with: answerData) as? [String: Any]
        else {
            return Answer(ok: false, data: nil, error: "The core's answer could not be read.")
        }
        let ok = (answer["success"] as? Bool) ?? false
        let error = (answer["error"] as? String) ?? ""
        return Answer(ok: ok, data: answer["data"], error: ok ? "" : (error.isEmpty ? "The core refused." : error))
    }

    static var version: String {
        let answer = invoke("xrayVersion")
        return ((answer.data as? [String: Any])?["version"] as? String) ?? "?"
    }

    /// The Xray outbound of a share link. The core reads the link itself, so every field it knows is kept.
    static func outbound(ofLink link: String) -> (outbound: [String: Any]?, error: String) {
        let answer = invoke("convertShareLinksToXrayJson", payload: ["text": link])
        guard answer.ok else {
            return (nil, answer.error)
        }
        guard let data = answer.data as? [String: Any],
              let outbounds = data["outbounds"] as? [[String: Any]],
              let first = outbounds.first
        else {
            return (nil, "The core read the link but made no server of it.")
        }
        return (first, "")
    }

    static func run(config: String) -> Answer {
        invoke("runXray", payload: ["xrayJson": config])
    }

    @discardableResult
    static func stop() -> Answer {
        invoke("stopXray")
    }
}
