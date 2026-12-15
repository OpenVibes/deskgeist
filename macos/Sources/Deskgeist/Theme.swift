import AppKit
import SwiftUI

extension Color {
    init(_ hex: UInt32) { self.init(nsColor: NSColor(hex)) }
}

extension NSColor {
    convenience init(_ hex: UInt32) {
        self.init(srgbRed: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1)
    }
}

enum Theme {
    static let ink = NSColor(0x0B0E0C)
    static let surface = Color(0x111512)
    static let line = Color(0x38413A)
    static let text = Color(0xE8EBE5)
    static let muted = Color(0x9DA69F)
    static let bone = Color(0xF1E9D6)
    static let green = Color(0x7CE38B)
    static let red = Color(0xF28B7A)

    static func display(_ size: CGFloat) -> Font { .custom("BricolageGrotesque-Bold", size: size) }
    static func body(_ size: CGFloat) -> Font { .custom("Geist-Regular", size: size) }
    static func strong(_ size: CGFloat) -> Font { .custom("Geist-Medium", size: size) }

    static let mark = resource("Mark")
    static let menuBar: NSImage = {
        let i = resource("MenuBar")
        i.size = NSSize(width: 18, height: 18)
        i.isTemplate = true
        return i
    }()

    private static func resource(_ name: String) -> NSImage {
        Bundle.main.url(forResource: name, withExtension: "png").flatMap(NSImage.init(contentsOf:)) ?? NSImage()
    }
}
