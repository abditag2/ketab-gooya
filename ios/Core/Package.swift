// swift-tools-version:5.9
import PackageDescription

// Everything of Ketab Gooya that needs no screen: text, books, the voice, the maker. `swift test` runs it on a Mac.
// ONNX Runtime is not in git: scripts/fetch_onnxruntime.sh puts it in Frameworks/.
let package = Package(
  name: "KetabCore",
  platforms: [.iOS(.v16), .macOS(.v13)],
  products: [.library(name: "KetabCore", targets: ["KetabCore"])],
  targets: [
    .binaryTarget(name: "onnxruntime", path: "Frameworks/onnxruntime.xcframework"),
    .target(
      name: "COrt", dependencies: ["onnxruntime"],
      linkerSettings: [
        .linkedLibrary("c++"),
        // for the part of ONNX Runtime's iOS library that reports to Microsoft, which the app switches off (cort.c)
        .linkedLibrary("sqlite3", .when(platforms: [.iOS])),
        .linkedLibrary("z", .when(platforms: [.iOS])),
        .linkedFramework("CoreML", .when(platforms: [.iOS])),
        .linkedFramework("Network", .when(platforms: [.iOS])),
        .linkedFramework("Security", .when(platforms: [.iOS])),
        .linkedFramework("SystemConfiguration", .when(platforms: [.iOS])),
      ]
    ),
    .target(name: "KetabCore", dependencies: ["COrt"]),
    .testTarget(name: "KetabCoreTests", dependencies: ["KetabCore"]),
  ]
)
