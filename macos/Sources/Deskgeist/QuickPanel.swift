import AppKit

/// The small window that drops in over whatever you're doing: ask, read, gone.
@MainActor
final class QuickPanel: NSObject, NSWindowDelegate {
    private final class Panel: NSPanel {
        override var canBecomeKey: Bool { true }
        var onEscape: (() -> Void)?
        override func cancelOperation(_ sender: Any?) { onEscape?() }
    }

    private unowned let model: AppModel
    private var panel: Panel?
    private var pane: WebPane?
    private var hiddenAt = Date.distantPast
    private var page = ""
    private static let small = NSSize(width: 660, height: 252), tall = NSSize(width: 660, height: 560)

    init(model: AppModel) { self.model = model }

    func isShowing(_ chat: String) -> Bool { panel?.isKeyWindow == true && page.hasSuffix(chat.replacingOccurrences(of: "#/c", with: "")) }
    func reset() { panel?.orderOut(nil); panel = nil; pane = nil }
    func toggle() { if let panel, panel.isVisible, panel.isKeyWindow { hide() } else { show() } }

    func show() {
        guard model.server != nil else { return model.open() }
        if let pane, !pane.ready { pane.load(again: true) }          // it was waiting at the sign-in page, or the server was off
        let p = panel ?? make()
        if let pane, Date().timeIntervalSince(hiddenAt) > 600 { pane.go("#/quick") }          // an old chat isn't what you came for
        if !p.isVisible, let s = NSScreen.screens.first(where: { $0.frame.contains(NSEvent.mouseLocation) }) ?? NSScreen.main {
            p.setFrameTopLeftPoint(NSPoint(x: s.visibleFrame.midX - p.frame.width / 2, y: s.visibleFrame.maxY - s.visibleFrame.height * 0.18))
        }
        p.makeKeyAndOrderFront(nil)
        if let v = pane?.view { p.makeFirstResponder(v) }
        pane?.run("document.querySelector('.composer textarea')?.focus()")
    }

    func hide() { hiddenAt = Date(); panel?.orderOut(nil) }

    private func make() -> Panel {
        let p = Panel(contentRect: NSRect(origin: .zero, size: Self.small), styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
        p.level = .floating
        p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .transient]
        p.isOpaque = false
        p.backgroundColor = .clear
        p.hasShadow = true
        p.hidesOnDeactivate = false
        p.animationBehavior = .utilityWindow
        p.appearance = NSAppearance(named: .darkAqua)
        p.delegate = self
        p.onEscape = { [weak self] in self?.hide() }

        let web = WebPane(model: model, kind: .quick)
        web.onMessage = { [weak self] type, d in self?.message(type, d) }
        let box = NSView(frame: p.contentLayoutRect)
        box.wantsLayer = true
        box.layer?.backgroundColor = Theme.ink.cgColor
        box.layer?.cornerRadius = 14
        box.layer?.cornerCurve = .continuous
        box.layer?.masksToBounds = true
        box.layer?.borderWidth = 1
        box.layer?.borderColor = NSColor(0x38413A).cgColor
        web.view.frame = box.bounds.insetBy(dx: 1, dy: 1)
        web.view.autoresizingMask = [.width, .height]
        box.addSubview(web.view)
        p.contentView = box
        web.load()
        panel = p
        pane = web
        return p
    }

    private func message(_ type: String, _ d: [String: Any]) {
        switch type {
        case "close": hide()
        case "open": hide(); if let h = d["hash"] as? String { model.open(h) }
        case "quick":
            page = d["hash"] as? String ?? ""
            resize(d["chat"] as? Bool == true ? Self.tall : Self.small)
        default: break
        }
    }

    private func resize(_ s: NSSize) {
        guard let p = panel, p.frame.size != s else { return }
        let f = NSRect(x: p.frame.minX, y: max(p.screen?.visibleFrame.minY ?? 0, p.frame.maxY - s.height), width: s.width, height: s.height)
        p.setFrame(f, display: true, animate: p.isVisible && !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion)
    }

    func windowDidResignKey(_ n: Notification) { if pane?.choosingFile != true { hide() } }
}
