import AppKit
@preconcurrency import UserNotifications

/// "The answer is ready" and "needs your OK", shown only when you're looking elsewhere.
@MainActor
final class Notifier: NSObject, UNUserNotificationCenterDelegate {
    var onOpen: ((String) -> Void)?
    private var center: UNUserNotificationCenter? { Bundle.main.bundleIdentifier == nil ? nil : .current() }

    func show(title: String, body: String, hash: String, urgent: Bool) {
        guard let center else { return }
        center.delegate = self
        let c = UNMutableNotificationContent()
        c.title = title
        c.body = body
        c.userInfo = ["hash": hash]
        if urgent { c.sound = .default }
        let request = UNNotificationRequest(identifier: hash, content: c, trigger: nil)      // one per chat: a newer one replaces it
        Task {
            guard (try? await center.requestAuthorization(options: [.alert, .sound])) == true else { return }
            try? await center.add(request)
        }
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent n: UNNotification) async -> UNNotificationPresentationOptions { [.banner, .list, .sound] }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive r: UNNotificationResponse) async {
        let hash = r.notification.request.content.userInfo["hash"] as? String
        await MainActor.run { if let hash { onOpen?(hash) } }
    }
}
