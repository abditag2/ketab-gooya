import XCTest
@testable import KetabCore

/// No model needed: what the model said for sentences of our own is kept in a file, with what the table should make of it.
final class WordSoundsTests: XCTestCase {
  private var sounds: WordSounds!

  override func setUpWithError() throws {
    sounds = try WordSounds.load(Repo.models.appendingPathComponent("words.tsv"))
  }

  private func fix(_ written: String, _ said: String) -> String {
    sounds.repair(written.split(" "), said.split(" ")).joined(separator: " ")
  }

  func testSameAsTheMeasuredOne() throws {
    let rows = try Repo.rows("word-sounds.tsv")
    XCTAssertEqual(89, rows.count)
    for row in rows { XCTAssertEqual(row[2].replace(" ", ""), fix(row[0], row[1]).replace(" ", ""), row[0]) }
  }

  func testNoEzafeThatNobodySays() {
    XCTAssertEqual("ketAb rA xAnd", fix("کتاب را خواند", "ketAb rA-ye xAnd"))
    XCTAssertEqual("dust va hamrAh", fix("دوست و همراه", "dust-e va hamrAh"))
    XCTAssertEqual("?in ketAb", fix("این کتاب", "?in-e ketAb"))
    XCTAssertEqual("barA-ye ?u", fix("برای او", "barAye-ye ?u"))
    XCTAssertEqual("ketAb-e man", fix("کتاب من", "ketAb-e man"))
  }

  func testCommonWordsAreSaidTheUsualWay() {
    XCTAssertEqual("kenAr-e panjare neSast", fix("کنار پنجره نشست", "kenAre-ye panjare neSast"))
    XCTAssertEqual("muhA-ye siyAhaS", fix("موهای سیاهش", "muhAye siyAhaS"))
  }

  func testTheEzafeStaysTheModels() {
    XCTAssertEqual("ketAb", fix("کتاب", "ketAb"))
    XCTAssertEqual("ketAb-e xub", fix("کتاب خوب", "ketAb-e xub"))
  }

  func testUnknownWordsStay() {
    XCTAssertEqual("zarqAmpur ?Amad", fix("ضرغامپور آمد", "zarqAmpur ?Amad"))
    XCTAssertEqual("a b c", sounds.repair(["کتاب"], ["a", "b", "c"]).joined(separator: " "))
  }

  func testWordsSaidAsTwoKeepTheirSpace() {
    XCTAssertEqual(["?a?sAb xordkon", "?ast"], sounds.repair(["اعصاب‌خردکن", "است"], ["?a?sAb", "xordkon", "?ast"]))
    XCTAssertEqual(["yek nafar", "kAfi", "nabud"], sounds.repair(["یکنفر", "کافی", "نبود"], ["yek", "nafar", "kAfi", "nabud"]))
    XCTAssertEqual(["panjare", "be"], sounds.repair(["پنجره", "به"], ["panjarebe"]))
  }

  func testLettersAllowTheirSounds() throws {
    let book = try XCTUnwrap(Spelling.fits("کتاب"))
    XCTAssertTrue(Rx(book).matches("ketAb"))
    XCTAssertFalse(Rx(book).matches("kotob"))
    XCTAssertNil(Spelling.fits("book"))
  }
}
