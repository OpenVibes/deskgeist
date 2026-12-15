// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "Deskgeist",
    platforms: [.macOS(.v14)],
    targets: [.executableTarget(name: "Deskgeist", path: "Sources/Deskgeist")]
)
