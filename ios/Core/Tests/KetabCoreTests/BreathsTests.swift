import XCTest
@testable import KetabCore

/// No model needed: the table is a text file.
final class BreathsTests: XCTestCase {
  private var breaths: Breaths!
  private let letters = PhonemeTokenizer(ids: [:], scores: [])  // one token for every letter

  override func setUpWithError() throws {
    breaths = try Breaths.load(Repo.models.appendingPathComponent("breaths.tsv"))
  }

  /// 24 sentences of our own: `clause | clause<TAB>places|places`, as the Python that the table was measured with answers.
  func testSameAsTheMeasuredOne() throws {
    let rows = try Repo.rows("breaths.tsv")
    XCTAssertEqual(24, rows.count)
    for row in rows {
      let clauses = row[0].split(" | ").map { $0.split(" ") }
      let right = row[1].split("|").map { p in Set(p.split(",").filter { !$0.isEmpty }.compactMap { Int($0) }) }
      XCTAssertEqual(right, breaths.after(clauses), row[0])
    }
  }

  func testABreathBeforeAnd() {
    let words = "قطار با نیم ساعت تأخیر به ایستگاه رسید و مسافران خسته یکی‌یکی از پله‌های آن پایین آمدند".split(" ")
    XCTAssertEqual([Set([words.firstIndex(of: "رسید") ?? -1])], breaths.after([words]))
  }

  func testAClauseIsCutAtItsBreaths() {
    XCTAssertEqual(["qatAr be ?istgAh resid", "va mosAferAn piyAde Sodand"], Phrases.breaths("qatAr be ?istgAh resid/ va mosAferAn piyAde Sodand", letters))
    XCTAssertEqual(["man raftam"], Phrases.breaths("man/ raftam", letters))  // a word alone is too short for the voice
    XCTAssertEqual(["man raftam va ?u ?Amad"], Phrases.breaths("man raftam va ?u ?Amad", letters))
  }
}
