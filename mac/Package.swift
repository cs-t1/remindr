// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "Remindr",
    platforms: [.macOS(.v14)],
    targets: [
        .target(name: "RemindrCore"),
        .executableTarget(name: "Remindr", dependencies: ["RemindrCore"]),
        .testTarget(name: "RemindrCoreTests", dependencies: ["RemindrCore"]),
    ],
    swiftLanguageModes: [.v5]
)
