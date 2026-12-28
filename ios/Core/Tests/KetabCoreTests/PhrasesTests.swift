import XCTest
@testable import KetabCore

final class PhrasesTests: XCTestCase {
  /// One token for every letter.
  private let letters = PhonemeTokenizer(ids: [:], scores: [])

  func testAClauseIsSaidInOneGo() {
    XCTAssertEqual(["man raftam va ?u ?Amad"], Phrases.cut("man raftam va ?u ?Amad", letters))
  }

  func testVeryLongClausesAreCutWhereAReaderBreathes() {
    let parts = Phrases.cut("man bA hame-ye dustAn-e qadimi-ye pedar be xAne-ye bozorg-e ?u raftam va ?u bA bacehA-ye kucak-e hamsAye be bAzAr-e Soluq-e Sahr ?Amad", letters)
    XCTAssertEqual(2, parts.count, "\(parts)")
    XCTAssertTrue(parts.last?.startsWith("va ?u") ?? false, "\(parts)")
  }

  func testGoftKeStaysTogether() {
    let parts = Phrases.cut("?u bA hame-ye dustAn-e qadimi-ye pedar be xAne-ye bozorg-e mA ?Amad va goft ke man fardA bA bacehA-ye kucak-e hamsAye be bAzAr miravam", letters)
    XCTAssertTrue(parts.count == 2 && !parts.contains { $0.endsWith("goft") }, "\(parts)")
  }

  func testAnEzafeIsNeverCut() {
    let parts = Phrases.cut("ketAb-e xub-e man ?injAst", letters)
    XCTAssertFalse(parts.contains { $0.endsWith("ketAbe") || $0.endsWith("xube") }, "\(parts)")
  }

  func testShortClausesJoin() {
    XCTAssertEqual(["na man raftam"], Phrases.join(["na", "man raftam"], letters))
  }

  func testRepeatedWordsGo() {
    XCTAssertEqual("Sab ke Sod", Pronouncer.once("Sab ke Sod Sod ke Sod", 3))
    XCTAssertEqual("yeki yeki ?Amad", Pronouncer.once("yeki yeki ?Amad", 2))
  }

  func testTheModelsAlphabetBecomesOurs() {
    XCTAssertEqual("Sab-e sard", Pronouncer.toRepr1("$/be1 s/rd"))
    XCTAssertEqual("sedA-ye bAd", Pronouncer.toRepr1("sedaye1 bad"))
  }

  func testSilenceAroundAndInsideSpeechIsCut() {
    func tone(_ ms: Int) -> [Float] { (0..<(ms * 24)).map { 0.2 * sin(Float($0) * 0.1) } }
    func quiet(_ ms: Int) -> [Float] { [Float](repeating: 0, count: ms * 24) }
    let x = Silence.trim(quiet(1100) + tone(500) + quiet(600) + tone(500) + quiet(700))
    XCTAssertEqual(30 + 500 + 200 + 500 + 50, x.count / 24)
    XCTAssertEqual(500, Silence.trim(quiet(500)).count / 24)
  }

  func testJavaRandomIsJavas() {
    // new java.util.Random(7): nextGaussian() three times
    var r = JavaRandom(7)
    let got = (0..<3).map { _ in r.nextGaussian() }
    XCTAssertEqual(got[0], 0.8452060657049847, accuracy: 1e-12)
    XCTAssertEqual(got[1], 0.9128761787534405, accuracy: 1e-12)
    XCTAssertEqual(got[2], -0.2870786364749953, accuracy: 1e-12)
  }

  func testHalfPrecision() {
    XCTAssertEqual(1, Voice.half(0x3C00))
    XCTAssertEqual(-2, Voice.half(0xC000))
    XCTAssertEqual(0.5, Voice.half(0x3800))
    XCTAssertEqual(0, Voice.half(0))
  }

  func testTextHelpersCountAsKotlinDoes() {
    // a half-space after a letter is one "character" for Swift, and two for the rules of the Android app
    XCTAssertTrue("می\u{200c}".endsWith("\u{200c}"))
    XCTAssertEqual(3, "می\u{200c}".length)
    XCTAssertEqual(["a", "", "b"], "a  b".split(" "))
    XCTAssertEqual("ab", " ab\n".trim())
    XCTAssertEqual(["x", "y"], Rx("\\d").split("x1y"))
    XCTAssertTrue(Rx("a|ab").matches("ab"))
    XCTAssertEqual("۱۲", persianDigits(12))
  }
}
