import AppKit
import SwiftUI
import WebKit

/// A web view that remembers the last mouse press: the page says "drag the window" a moment later, and AppKit wants that press.
final class PressView: WKWebView {
    private(set) var press: NSEvent?
    override func mouseDown(with event: NSEvent) { press = event; super.mouseDown(with: event) }
}

/// One web view on the server's web app. The main window and the quick panel have one each and share the sign-in.
@MainActor
final class WebPane: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler, WKDownloadDelegate {
    enum Kind { case main, quick }

    let view: PressView
    let kind: Kind
    var onMessage: ((String, [String: Any]) -> Void)?
    private unowned let model: AppModel
    private var loaded: URL?
    private var pending: String?
    private(set) var ready = false
    private(set) var choosingFile = false

    init(model: AppModel, kind: Kind) {
        self.model = model
        self.kind = kind
        let cfg = WKWebViewConfiguration()
        cfg.websiteDataStore = Snapshot.path == nil ? .default() : Snapshot.store
        cfg.applicationNameForUserAgent = "DeskgeistMac/0.1 Safari/605.1.15"
        cfg.preferences.inactiveSchedulingPolicy = .none        // answers keep arriving while the window is closed
        cfg.userContentController.addUserScript(WKUserScript(source: "document.documentElement.classList.add('in-mac-app')", injectionTime: .atDocumentStart, forMainFrameOnly: true))
        view = PressView(frame: .zero, configuration: cfg)
        super.init()
        cfg.userContentController.add(Weak(self), name: "deskgeist")
        view.navigationDelegate = self
        view.uiDelegate = self
        view.underPageBackgroundColor = Theme.ink
        view.setValue(false, forKey: "drawsBackground")
    }

    private var home: URL? { model.server.flatMap { URL(string: $0.absoluteString + "/app/" + (kind == .quick ? "#/quick" : "")) } }

    func load(again: Bool = false) {
        guard let home, again || loaded != home else { return }
        loaded = home
        ready = false
        view.load(URLRequest(url: home))
    }

    func reload() { view.url?.host() == model.server?.host() && view.url?.scheme != "about" ? { _ = view.reload() }() : load(again: true) }

    /// Open a page of the app, now or as soon as it has started.
    func go(_ hash: String) {
        guard ready else { pending = hash; return load() }
        run("window.deskgeist.go(\(Self.js(hash)))")
    }

    func run(_ code: String) { view.evaluateJavaScript(code + ";0", completionHandler: nil) }
    static func js(_ s: String) -> String { String(data: try! JSONEncoder().encode(s), encoding: .utf8)! }

    // ---------------------------------------------------------------- what the page tells us

    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
        guard m.frameInfo.isMainFrame, m.frameInfo.securityOrigin.host == model.server?.host(), let d = m.body as? [String: Any], let type = d["type"] as? String else { return }
        switch type {
        case "ready":
            ready = true
            if let p = pending { pending = nil; go(p) }
            Snapshot.take(self)
        case "drag":
            if let e = view.press, NSEvent.pressedMouseButtons & 1 == 1 { view.window?.performDrag(with: e) }
        case "zoom":
            if kind == .main { view.window?.performZoom(nil) }
        default:
            onMessage?(type, d)
            if kind == .main { mainMessage(type, d) }
        }
    }

    private func mainMessage(_ type: String, _ d: [String: Any]) {
        switch type {
        case "model":
            model.loadedModel = d["name"] as? String
            model.engineOn = d["engine"] as? Bool ?? true
        case "waiting":
            model.waiting = d["count"] as? Int ?? 0
            NSApp.dockTile.badgeLabel = model.waiting > 0 ? "\(model.waiting)" : nil
        case "notify":
            guard let hash = d["hash"] as? String, !model.quick.isShowing(hash) else { return }
            model.notifier.show(title: d["title"] as? String ?? "Deskgeist", body: d["body"] as? String ?? "", hash: hash, urgent: d["kind"] as? String == "ask")
        default: break
        }
    }

    // ---------------------------------------------------------------- navigation

    func webView(_ v: WKWebView, decidePolicyFor a: WKNavigationAction, decisionHandler: @escaping @MainActor (WKNavigationActionPolicy) -> Void) {
        guard let url = a.request.url else { return decisionHandler(.cancel) }
        if a.shouldPerformDownload { return decisionHandler(.download) }
        if url.scheme == "deskgeist-app" {
            if url.host() == "retry" { load(again: true) } else { NSApp.sendAction(Selector(("showSettingsWindow:")), to: nil, from: nil) }
            return decisionHandler(.cancel)
        }
        let ours = url.host() == model.server?.host() && url.port == model.server?.port
        if url.scheme == "about" || url.scheme == "blob" || (ours && a.targetFrame != nil) { return decisionHandler(.allow) }
        decisionHandler(.cancel)
        openOutside(url)
    }

    private func openOutside(_ url: URL) {
        if ["http", "https", "mailto"].contains(url.scheme?.lowercased() ?? "") { NSWorkspace.shared.open(url) }
    }

    func webView(_ v: WKWebView, createWebViewWith c: WKWebViewConfiguration, for a: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        guard let url = a.request.url else { return nil }
        if url.host() == model.server?.host(), url.path().hasPrefix("/api/v1/files/") { save(url) } else { openOutside(url) }
        return nil
    }

    /// A picture or document from a chat: the browser isn't signed in, so save it from here.
    private func save(_ url: URL) {
        Task {
            await view.startDownload(using: URLRequest(url: url)).delegate = self
        }
    }

    func webView(_ v: WKWebView, navigationAction: WKNavigationAction, didBecome d: WKDownload) { d.delegate = self }

    private var saving: [ObjectIdentifier: URL] = [:]

    func download(_ d: WKDownload, decideDestinationUsing r: URLResponse, suggestedFilename name: String) async -> URL? {
        let dir = Snapshot.folder ?? FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
        let base = (name as NSString).deletingPathExtension, ext = (name as NSString).pathExtension
        var to = dir.appending(path: name), n = 2
        while FileManager.default.fileExists(atPath: to.path) { to = dir.appending(path: "\(base) \(n)" + (ext.isEmpty ? "" : ".\(ext)")); n += 1 }
        saving[ObjectIdentifier(d)] = to
        return to
    }

    func downloadDidFinish(_ d: WKDownload) {
        if let u = saving.removeValue(forKey: ObjectIdentifier(d)), Snapshot.folder == nil { NSWorkspace.shared.activateFileViewerSelecting([u]) }
    }

    func webView(_ v: WKWebView, didFailProvisionalNavigation n: WKNavigation!, withError e: Error) { offline(e) }
    func webView(_ v: WKWebView, didFail n: WKNavigation!, withError e: Error) { offline(e) }
    func webViewWebContentProcessDidTerminate(_ v: WKWebView) { load(again: true) }

    private func offline(_ e: Error) {
        let n = e as NSError
        if n.code == NSURLErrorCancelled || n.domain == "WebKitErrorDomain" { return }
        ready = false
        let host = (model.server?.absoluteString ?? "").replacingOccurrences(of: "<", with: "")
        view.loadHTMLString("""
        <!doctype html><meta charset="utf-8"><style>
        body{margin:0;height:100vh;display:grid;place-items:center;background:#0B0E0C;color:#E8EBE5;font:15px/1.55 Geist,system-ui}
        div{max-width:29rem;padding:2rem} h1{font:700 30px/1.1 "Bricolage Grotesque",system-ui;letter-spacing:-.02em;margin:0 0 .6rem} p{color:#9DA69F;margin:0 0 1.3rem}
        a{display:inline-block;margin-right:.5rem;padding:.5rem 1rem;border-radius:7px;text-decoration:none;font-weight:500;background:#F1E9D6;color:#0B0E0C} a.q{background:#181D19;color:#E8EBE5}
        </style><div><h1>Nobody under the desk</h1><p>\(host) didn't answer. If your server is on a private network like Tailscale, check that you're connected and that it is on.</p>
        <a href="deskgeist-app://retry">Try again</a><a class="q" href="deskgeist-app://settings">Change server</a></div>
        """, baseURL: nil)
    }

    func webView(_ v: WKWebView, runOpenPanelWith p: WKOpenPanelParameters, initiatedByFrame f: WKFrameInfo) async -> [URL]? {
        let o = NSOpenPanel()
        o.allowsMultipleSelection = p.allowsMultipleSelection
        choosingFile = true
        defer { choosingFile = false }
        return await o.begin() == .OK ? o.urls : nil
    }
}

/// WKUserContentController keeps its handler alive; this breaks the cycle.
private final class Weak: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ t: WKScriptMessageHandler) { target = t }
    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) { target?.userContentController(c, didReceive: m) }
}

struct WebContainer: NSViewRepresentable {
    let pane: WebPane
    func makeNSView(context: Context) -> WKWebView { pane.load(); return pane.view }
    func updateNSView(_ v: WKWebView, context: Context) {}
}
