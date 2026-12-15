import AppKit
import Carbon.HIToolbox

enum Shortcut: String, CaseIterable, Identifiable {
    case optionSpace, controlSpace, commandOptionSpace, off
    var id: String { rawValue }
    var label: String {
        switch self {
        case .optionSpace: "⌥ Space"
        case .controlSpace: "⌃ Space"
        case .commandOptionSpace: "⌥⌘ Space"
        case .off: "Off"
        }
    }
    var modifiers: Int? {
        switch self {
        case .optionSpace: optionKey
        case .controlSpace: controlKey
        case .commandOptionSpace: optionKey | cmdKey
        case .off: nil
        }
    }
}

/// A system-wide shortcut. Carbon's hot keys need no accessibility permission.
@MainActor
final class Hotkey {
    private static var fire: (@MainActor () -> Void)?
    private var ref: EventHotKeyRef?

    init(_ action: @escaping @MainActor () -> Void) {
        Self.fire = action
        var spec = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
        InstallEventHandler(GetApplicationEventTarget(), { _, _, _ in
            MainActor.assumeIsolated { Hotkey.fire?() }
            return noErr
        }, 1, &spec, nil, nil)
    }

    /// False when the system refuses it, because another app has it.
    @discardableResult
    func use(_ s: Shortcut) -> Bool {
        if let ref { UnregisterEventHotKey(ref) }
        ref = nil
        guard let m = s.modifiers else { return true }
        return RegisterEventHotKey(UInt32(kVK_Space), UInt32(m), EventHotKeyID(signature: 0x4447_5354, id: 1), GetApplicationEventTarget(), 0, &ref) == noErr
    }
}
