import AppKit
import ServiceManagement
import SwiftUI

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationDidFinishLaunching(_ n: Notification) {
        NSApp.appearance = NSAppearance(named: .darkAqua)
        let model = AppModel.shared
        if Snapshot.path != nil {
            Task { await Snapshot.signIn(model.main); model.start(); if Snapshot.quick { model.quick.show() } }
        } else { model.start() }
    }
    func applicationShouldHandleReopen(_ s: NSApplication, hasVisibleWindows v: Bool) -> Bool { if !v { AppModel.shared.open() }; return true }
    func applicationShouldTerminateAfterLastWindowClosed(_ s: NSApplication) -> Bool { false }
}

@main
struct DeskgeistApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @StateObject private var model = AppModel.shared

    var body: some Scene {
        Window("Deskgeist", id: "main") { MainView().environmentObject(model) }
            .windowStyle(.hiddenTitleBar)
            .defaultSize(width: 1240, height: 820)
            .commands {
                CommandGroup(replacing: .newItem) {
                    Button("New Chat") { model.open("#/") }.keyboardShortcut("n")
                    Button("Quick Question") { model.quick.show() }
                    Button("Jump To…") { model.open(); model.main.run("window.deskgeist.palette()") }.keyboardShortcut("k")
                }
                CommandMenu("Go") {
                    Button("Chats") { model.open("#/") }.keyboardShortcut("1")
                    Button("Models") { model.open("#/models") }.keyboardShortcut("2")
                    Button("Connectors") { model.open("#/connectors") }.keyboardShortcut("3")
                    Button("Settings for Every Chat") { model.open("#/settings") }.keyboardShortcut("4")
                    Divider()
                    Button("Reload") { model.main.reload() }.keyboardShortcut("r")
                }
            }

        Settings { SettingsView().environmentObject(model) }

        MenuBarExtra {
            Text(model.status)
            if model.waiting > 0 { Text(model.waiting == 1 ? "1 chat needs your OK" : "\(model.waiting) chats need your OK") }
            Divider()
            Button("Quick Question\(model.shortcut == .off ? "" : "  \(model.shortcut.label)")") { model.quick.show() }
            Button("Open Deskgeist") { model.open() }
            Button("New Chat") { model.open("#/") }
            Divider()
            SettingsLink { Text("Settings…") }
            Button("Quit Deskgeist") { NSApp.terminate(nil) }
        } label: {
            Image(nsImage: Theme.menuBar)
            if model.waiting > 0 { Text("\(model.waiting)") }
        }
    }
}

struct MainView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        Group { if model.server == nil { SetupView() } else { WebContainer(pane: model.main).ignoresSafeArea() } }
            .frame(minWidth: 760, minHeight: 520)
            .background(Color(nsColor: Theme.ink))
            .background(WindowButtons())
            .onAppear { model.showWindow = { openWindow(id: "main") } }
            .onReceive(NotificationCenter.default.publisher(for: NSWindow.willEnterFullScreenNotification)) { _ in model.main.run("document.documentElement.classList.add('full')") }
            .onReceive(NotificationCenter.default.publisher(for: NSWindow.willExitFullScreenNotification)) { _ in model.main.run("document.documentElement.classList.remove('full')") }
    }
}

/// Centres the close, minimise and zoom buttons in the page's own 52-point top bar.
private struct WindowButtons: NSViewRepresentable {
    final class Probe: NSView {
        override func viewDidMoveToWindow() {
            guard let w = window else { return }
            for n in [NSWindow.didResizeNotification, NSWindow.didBecomeKeyNotification, NSWindow.didResignKeyNotification, NSWindow.didExitFullScreenNotification] {
                NotificationCenter.default.addObserver(self, selector: #selector(place), name: n, object: w)
            }
            place()
        }
        @objc func place() {
            guard let w = window, !w.styleMask.contains(.fullScreen), let close = w.standardWindowButton(.closeButton), let bar = close.superview?.superview else { return }
            bar.frame = NSRect(x: 0, y: w.frame.height - 52, width: w.frame.width, height: 52)
            for (i, b) in [NSWindow.ButtonType.closeButton, .miniaturizeButton, .zoomButton].enumerated() {
                guard let b = w.standardWindowButton(b) else { continue }
                b.setFrameOrigin(NSPoint(x: 19 + CGFloat(i) * 22, y: (52 - b.frame.height) / 2))
            }
        }
    }
    func makeNSView(context: Context) -> Probe { Probe() }
    func updateNSView(_ v: Probe, context: Context) { v.place() }
}

/// First launch: where is the desk?
struct SetupView: View {
    @EnvironmentObject private var model: AppModel
    @State private var address = ""
    @State private var checking = false
    @State private var problem: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Image(nsImage: Theme.mark).resizable().frame(width: 84, height: 84)
            Text("The mind under your desk.").font(Theme.display(34)).kerning(-0.7).foregroundStyle(Theme.text)
            Text("Where does Deskgeist run? Type the address of your computer or server, for example http://100.64.0.1:8920.")
                .font(Theme.body(15)).foregroundStyle(Theme.muted).fixedSize(horizontal: false, vertical: true)
            TextField("", text: $address, prompt: Text("http://my-server:8920").foregroundStyle(Theme.muted.opacity(0.6)))
                .textFieldStyle(.plain).font(Theme.body(15)).padding(11)
                .background(RoundedRectangle(cornerRadius: 7).fill(Theme.surface))
                .overlay(RoundedRectangle(cornerRadius: 7).stroke(Theme.line))
                .onSubmit(connect).padding(.top, 6)
            if let problem { Text(problem).font(Theme.body(14)).foregroundStyle(Theme.red).fixedSize(horizontal: false, vertical: true) }
            Button(action: connect) {
                Text(checking ? "Looking…" : "Connect").font(Theme.strong(15)).padding(.horizontal, 18).padding(.vertical, 9)
                    .background(RoundedRectangle(cornerRadius: 7).fill(Theme.bone)).foregroundStyle(Color(nsColor: Theme.ink))
            }
            .buttonStyle(.plain).disabled(checking || address.isEmpty).opacity(address.isEmpty ? 0.5 : 1)
        }
        .frame(width: 430).frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func connect() {
        checking = true
        problem = nil
        Task {
            if let ok = await AppModel.check(address) { model.connect(to: ok) }
            else { problem = "No Deskgeist answered there. Check the address, and that you're on the same network or Tailscale." }
            checking = false
        }
    }
}

struct SettingsView: View {
    @EnvironmentObject private var model: AppModel
    @State private var address = ""
    @State private var note = ""
    @State private var atLogin = SMAppService.mainApp.status == .enabled

    var body: some View {
        Form {
            Section("Server") {
                HStack { TextField("Address", text: $address).onSubmit(save); Button("Save", action: save) }
                if !note.isEmpty { Text(note).foregroundStyle(.secondary) }
            }
            Section {
                Picker("Quick question", selection: $model.shortcut) { ForEach(Shortcut.allCases) { Text($0.label).tag($0) } }
                if model.shortcutTaken { Text("Another app already uses that shortcut. Pick a different one.").foregroundStyle(.secondary) }
                Toggle("Open at login", isOn: $atLogin).onChange(of: atLogin) { _, on in
                    do { on ? try SMAppService.mainApp.register() : try SMAppService.mainApp.unregister() } catch { note = error.localizedDescription; atLogin = SMAppService.mainApp.status == .enabled }
                }
            } footer: { Text("Models, connectors, keys and your account are in the app itself.").foregroundStyle(.secondary) }
        }
        .formStyle(.grouped).frame(width: 470).fixedSize(horizontal: false, vertical: true)
        .onAppear { address = model.address }
    }

    private func save() {
        note = "Looking…"
        Task {
            if let ok = await AppModel.check(address) { address = ok; model.connect(to: ok); note = "Connected." } else { note = "No Deskgeist answered at that address." }
        }
    }
}
