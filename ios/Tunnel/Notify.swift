import Foundation
import NetworkExtension
import UserNotifications

/// Notifications the tunnel raises itself, on the phone, with no server involved: the VPN went down without the
/// user asking, or it could not come up. iOS shows them only while the app is not on screen; with the app open,
/// the app says the same on Home. Nothing is shown unless the user allowed notifications for v2pher.
enum Notify {
    /// Posts one notification, and calls `done` when iOS has taken it (or at once when it is not allowed).
    static func post(title: String, body: String, done: (() -> Void)? = nil) {
        let center = UNUserNotificationCenter.current()
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else {
                done?()
                return
            }
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = body
            content.sound = .default
            // One identifier: a newer notice replaces the older one instead of piling up
            let request = UNNotificationRequest(identifier: "v2pher.tunnel", content: content, trigger: nil)
            center.add(request) { _ in
                done?()
            }
        }
    }

    /// Takes away a notice that no longer holds, as when the VPN is back on.
    static func clear() {
        let center = UNUserNotificationCenter.current()
        center.removeDeliveredNotifications(withIdentifiers: ["v2pher.tunnel"])
    }

    /// What to say when iOS stops the tunnel, or nil when the user turned it off themselves.
    static func words(for reason: NEProviderStopReason) -> (title: String, body: String)? {
        switch reason {
        case .userInitiated:
            return nil
        case .noNetworkAvailable, .unrecoverableNetworkChange:
            return ("VPN Disconnected", "The network changed or was lost. Open v2pher to connect again.")
        case .superceded:
            return ("VPN Disconnected", "Another VPN took over. v2pher is off.")
        case .providerDisabled, .configurationDisabled, .configurationRemoved:
            return ("VPN Turned Off", "v2pher's VPN was turned off or removed in Settings.")
        case .appUpdate:
            return ("VPN Disconnected", "v2pher was updated. Open it to connect again.")
        case .connectionFailed, .providerFailed, .configurationFailed, .authenticationCanceled:
            return ("VPN Disconnected", "The connection failed. Open v2pher to see why and connect again.")
        default:
            return ("VPN Disconnected", "v2pher is no longer protecting this iPhone. Open it to connect again.")
        }
    }
}
