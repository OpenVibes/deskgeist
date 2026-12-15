import AppKit
import WebKit

/// Layout checks without screen recording, against a throwaway server only:
/// DESKGEIST_SNAPSHOT=/x.png DESKGEIST_APP_SERVER=http://127.0.0.1:8921 DESKGEIST_SNAPSHOT_LOGIN=email:password
/// [DESKGEIST_SNAPSHOT_HASH='#/models'] [DESKGEIST_SNAPSHOT_QUICK=1] [DESKGEIST_SNAPSHOT_JS=…] [DESKGEIST_SNAPSHOT_WAIT=2]
@MainActor
enum Snapshot {
    private static let env = ProcessInfo.processInfo.environment
    static let path = env["DESKGEIST_SNAPSHOT"]
    static let folder = path.map { URL(filePath: $0).deletingLastPathComponent() }          // saved files go beside the picture
    static let server = path == nil ? nil : env["DESKGEIST_APP_SERVER"]
    static let quick = env["DESKGEIST_SNAPSHOT_QUICK"] != nil
    static let store = WKWebsiteDataStore.nonPersistent()
    private static var taken = false

    static func signIn(_ pane: WebPane) async {
        guard let server, let login = env["DESKGEIST_SNAPSHOT_LOGIN"]?.split(separator: ":", maxSplits: 1).map(String.init), login.count == 2,
              let url = URL(string: server + "/api/v1/auth/login") else { return }
        var r = URLRequest(url: url)
        r.httpMethod = "POST"
        r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        r.httpBody = try? JSONEncoder().encode(["email": login[0], "password": login[1]])
        guard let (_, resp) = try? await URLSession.shared.data(for: r), let h = resp as? HTTPURLResponse, let fields = h.allHeaderFields as? [String: String] else { return }
        for c in HTTPCookie.cookies(withResponseHeaderFields: fields, for: url) { await store.httpCookieStore.setCookie(c) }
    }

    static func take(_ pane: WebPane) {
        guard let path, !taken, quick == (pane.kind == .quick) else { return }
        taken = true
        Task {
            if let h = env["DESKGEIST_SNAPSHOT_HASH"] { pane.go(h) }
            try? await Task.sleep(for: .seconds(1))
            if let js = env["DESKGEIST_SNAPSHOT_JS"] { pane.run(js) }
            try? await Task.sleep(for: .seconds(Double(env["DESKGEIST_SNAPSHOT_WAIT"] ?? "") ?? 1.5))
            print("window:", pane.view.window?.frame ?? .zero, "buttons:", pane.view.window?.standardWindowButton(.closeButton).map { $0.convert($0.bounds, to: nil) } ?? .zero)
            if let img = try? await pane.view.takeSnapshot(configuration: nil), let t = img.tiffRepresentation, let png = NSBitmapImageRep(data: t)?.representation(using: .png, properties: [:]) {
                try? png.write(to: URL(filePath: path))
            }
            exit(0)
        }
    }
}
