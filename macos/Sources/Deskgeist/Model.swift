import AppKit
import Foundation

/// Which server the app talks to, and what the page last said about it.
@MainActor
final class AppModel: ObservableObject {
    static let shared = AppModel()
    static let port = 8920

    @Published var address: String { didSet { UserDefaults.standard.set(address, forKey: "server") } }
    @Published var shortcut: Shortcut { didSet { UserDefaults.standard.set(shortcut.rawValue, forKey: "shortcut"); shortcutTaken = !hotkey.use(shortcut) } }
    @Published var shortcutTaken = false
    @Published var loadedModel: String?
    @Published var engineOn = true
    @Published var waiting = 0

    private(set) lazy var main = WebPane(model: self, kind: .main)
    private(set) lazy var quick = QuickPanel(model: self)
    let notifier = Notifier()
    private lazy var hotkey = Hotkey { [weak self] in self?.quick.toggle() }

    private init() {
        address = Snapshot.server ?? UserDefaults.standard.string(forKey: "server") ?? ""
        shortcut = UserDefaults.standard.string(forKey: "shortcut").flatMap(Shortcut.init) ?? .optionSpace
    }

    func start() {
        notifier.onOpen = { [weak self] in self?.open($0) }
        if Snapshot.path == nil { shortcutTaken = !hotkey.use(shortcut) }
        if server != nil { main.load() }              // keeps notifications coming with the window closed
    }

    var server: URL? { address.isEmpty ? nil : URL(string: address) }

    var status: String {
        if server == nil { return "No server yet" }
        if !engineOn { return "The engine is off" }
        return loadedModel.map { "\($0) is awake" } ?? "The model is asleep"
    }

    /// Bring the main window to the front, at a page if given.
    func open(_ hash: String? = nil) {
        NSApp.activate()
        if let w = main.view.window, w.isVisible || w.isMiniaturized { w.makeKeyAndOrderFront(nil) } else { showWindow?() }
        if let hash { main.go(hash) }
    }
    var showWindow: (() -> Void)?

    func connect(to base: String) {
        address = base
        main.load(again: true)
        quick.reset()
    }

    /// The tidy address if a Deskgeist server answers there.
    static func check(_ raw: String) async -> String? {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty { return nil }
        if !s.contains("://") { s = "http://" + s }
        guard var c = URLComponents(string: s), c.host != nil else { return nil }
        c.path = ""; c.query = nil; c.fragment = nil
        if let plain = c.string, await answers(plain) { return plain }
        guard c.port == nil else { return nil }
        c.port = port
        if let full = c.string, await answers(full) { return full }
        return nil
    }

    private static func answers(_ base: String) async -> Bool {
        guard let url = URL(string: base + "/api/v1/health") else { return false }
        var r = URLRequest(url: url)
        r.timeoutInterval = 6
        guard let (data, _) = try? await URLSession.shared.data(for: r),
              let j = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return false }
        return j["app"] as? String == "deskgeist"
    }
}
