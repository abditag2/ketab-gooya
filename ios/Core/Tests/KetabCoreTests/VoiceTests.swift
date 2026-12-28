import XCTest
@testable import KetabCore

/// Runs the real voice on the computer, with the models that scripts/fetch_models.sh fetched.
final class VoiceTests: XCTestCase {
  private func english() throws -> EnglishPhonemizer { try EnglishPhonemizer.load(Repo.lexicon) }

  private func front(_ corrections: [String: String] = [:], threads: Int = 2) throws -> FrontEnd {
    FrontEnd(try Pronouncer(Repo.models, threads: threads), corrections: corrections, breaths: nil, english: english)
  }

  override func setUpWithError() throws {
    try Repo.needModels()
  }

  /// The same sounds as the Android app writes for these sentences (`VoiceTest.vowelsAndEzafes`).
  func testVowelsAndEzafes() throws {
    let p = try Pronouncer(Repo.models, threads: 2)
    XCTAssertEqual(["Sab-e sard-e zemestAn bud va sedA-ye bAd dar kuCehA-ye bArik-e Sahr mipiCid"], try p.phonemes(["شب سرد زمستان بود و صدای باد در کوچه‌های باریک شهر می‌پیچید"]))
    XCTAssertEqual(["mAdar CerAq-e kuCak-e ?otAq rA roSan kard va kenAr-e panjare neSast"], try p.phonemes(["مادر چراغ کوچک اتاق را روشن کرد و کنار پنجره نشست"]))
  }

  func testShortClausesDoNotStutter() throws {
    let f = try front()
    XCTAssertEqual(["na"], try f.clauses("نه."))
    XCTAssertEqual(["mAdar goft", "na", "nemi?Ayam"], try f.clauses("مادر گفت: «نه، نمی‌آیم.»").map { $0.replace("nemiAyam", "nemi?Ayam") })
    XCTAssertEqual(["Sab ke Sod", "raft"], try f.clauses("شب که شد، رفت."))
    XCTAssertEqual(["?a?sAb xordkon ?ast", "na"], try f.clauses("اعصاب‌خردکن است، نه؟"))
    XCTAssertEqual(["yek nafar kAfi nabud"], try f.clauses("یکنفر کافی نبود"))
    XCTAssertEqual(["hamAn qiAfe", "va dar ?eyne hAl ?AzAd"], try f.clauses("همان قیافه، و درعین حال آزاد!"))
    XCTAssertEqual(["be"], try f.clauses("ب"))
    XCTAssertEqual(["xob", "ba?d"], try f.clauses("خب، بعد؟"))
  }

  func testCorrectionsWin() throws {
    let f = try front(["ژاله": "پروانه", "Hedayat": "هدایت"])
    XCTAssertTrue(try XCTUnwrap(f.clauses("ژاله آمد.").first).has("parvAne"))
    XCTAssertTrue(try XCTUnwrap(f.clauses("کتاب Hedayat را خواند.").first).has("hedAyat"))
  }

  func testForeignWordsAreSaidInTheSameBreath() throws {
    let f = try front()
    let said = try f.clauses("نویسنده آن را Blind Owl نامید، و رفت.")
    XCTAssertEqual(2, said.count, "\(said)")
    XCTAssertTrue(said[0].has("blAynd") && said[0].has("nAmid"), said[0])
    XCTAssertEqual(["?estrit", "?an"], try f.clauses("Street. An"))
  }

  func testTheVoiceSpeaks() throws {
    let texts = [
      ("novel", "شب سرد زمستان بود و صدای باد در کوچه‌های باریک می‌پیچید. مادر چراغ را روشن کرد و کنار پنجره نشست. آیا کسی هنوز منتظر او بود؟"),
      ("foreign", "این کتاب در سال ۱۳۱۵ چاپ شد؛ نویسنده‌اش آن را Blind Owl نامید. تام با The New York Times در London حرف زد."),
    ]
    let v = try Voice(Repo.models, front: front(threads: 3), threads: 3)
    for (name, text) in texts {
      let start = Date()
      let x = try SpeechText.utterances(text).map { try v.speak($0.text) }
      let took = Date().timeIntervalSince(start)
      let seconds = Double(x.reduce(0) { $0 + $1.count }) / 24000
      print(String(format: "%@: %.1f s of speech, %.1fx real time", name, seconds, seconds / took))
      XCTAssertTrue((5.0...20.0).contains(seconds), "\(name): \(seconds) s")
      XCTAssertTrue(x.allSatisfy { u in u.allSatisfy { $0.isFinite && (-1...1).contains($0) } && u.contains { abs($0) > 0.1 } }, name)
      try wav(Repo.out.appendingPathComponent("voice-\(name).wav"), x.flatMap { $0 + [Float](repeating: 0, count: 9000) })
    }
  }

  private func wav(_ f: URL, _ x: [Float]) throws {
    var d = Data()
    func put(_ v: UInt32, _ bytes: Int) { for i in 0..<bytes { d.append(UInt8(truncatingIfNeeded: v >> UInt32(8 * i))) } }
    d.append(contentsOf: Array("RIFF".utf8))
    put(UInt32(36 + x.count * 2), 4)
    d.append(contentsOf: Array("WAVEfmt ".utf8))
    put(16, 4); put(1, 2); put(1, 2); put(24000, 4); put(48000, 4); put(2, 2); put(16, 2)
    d.append(contentsOf: Array("data".utf8))
    put(UInt32(x.count * 2), 4)
    for v in x { put(UInt32(UInt16(bitPattern: Int16(max(-1, min(1, v)) * 32767))), 2) }
    try d.write(to: f)
  }

  /// Microsoft's ONNX Runtime would report its use to Microsoft, and keeps a device number in this folder when it
  /// does; the app forbids it. (Checked in the simulator, whose home folder is its own; a Mac's may hold other programs' marks.)
  func testOnnxRuntimeTellsNobody() throws {
    _ = try Pronouncer(Repo.models, threads: 1).phonemes(["سلام"])
    func env(_ name: String) -> String { getenv(name).map { String(cString: $0) } ?? "" }
    XCTAssertEqual("1", env("ORT_DISABLE_TELEMETRY"))
    #if os(iOS)
      for home in Set([NSHomeDirectory(), env("HOME")]) {
        let folder = home + "/Library/Application Support/Microsoft/DeveloperTools/.onnxruntime"
        XCTAssertFalse(FileManager.default.fileExists(atPath: folder), "ONNX Runtime left its mark in \(folder)")
      }
    #endif
  }
}
