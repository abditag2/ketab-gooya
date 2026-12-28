import Foundation
import XCTest
@testable import KetabCore

/// Where the files shared with the Android app are: the tests read them from their place in the repository.
enum Repo {
  static let root: URL = {
    var u = URL(fileURLWithPath: #filePath)
    for _ in 0..<5 { u.deleteLastPathComponent() }
    return u
  }()

  static let models = root.appendingPathComponent("app/src/main/assets/models")
  static let lexicon = root.appendingPathComponent("app/src/main/assets/lexicon_en.tsv")

  /// The lines of a file that the Android tests keep in app/src/test/resources.
  static func rows(_ name: String) throws -> [[String]] {
    try String(contentsOf: root.appendingPathComponent("app/src/test/resources/" + name), encoding: .utf8).lines().filter { !$0.isBlank }.map { $0.split("\t") }
  }

  /// Tests of the models are skipped until scripts/fetch_models.sh has run; where KETAB_NEED_MODELS is set they fail instead.
  static func needModels() throws {
    let there = FileManager.default.fileExists(atPath: models.appendingPathComponent("pocket_flow.onnx").path)
    if ProcessInfo.processInfo.environment["KETAB_NEED_MODELS"] != nil { XCTAssertTrue(there, "the models are missing: run scripts/fetch_models.sh") }
    try XCTSkipUnless(there, "the models are missing: run scripts/fetch_models.sh")
  }

  /// A folder for what a test makes: KETAB_OUT, or a temporary one.
  static let out: URL = {
    let u = ProcessInfo.processInfo.environment["KETAB_OUT"].map { URL(fileURLWithPath: $0) } ?? FileManager.default.temporaryDirectory.appendingPathComponent("ketab-tests")
    try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
    return u
  }()

  static func temp(_ name: String) -> URL {
    FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + name)
  }
}
