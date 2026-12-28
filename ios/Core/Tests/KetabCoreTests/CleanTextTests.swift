import XCTest
@testable import KetabCore

extension Repo {
  /// The numbers of the clean-up network, where the Android app keeps them.
  static let cleaner = root.appendingPathComponent("app/src/main/resources/cleaner.bin")
}

final class CleanTextTests: XCTestCase {
  private var cleaner: Cleaner!

  override func setUpWithError() throws {
    cleaner = try Cleaner(Repo.cleaner)
  }

  private func line(_ text: String, _ y: Int, _ x0: Int = 100, _ x1: Int = 900, _ start: Bool = false) -> Line {
    Line([x0, y, x1, y + 30], text, text, .BODY, start)
  }

  private func page(_ l: [Line], rules: [[Double]] = []) -> Page {
    Page("p", 1000, 1500, l, Array(l.indices), [], [], rules: rules)
  }

  private func heard(_ pages: [Page]) -> [String] {
    cleaner.mark(pages)
    Paragraphs.mend(pages)
    return BookRenderer().render(pages).flatMap { $0 }.compactMap { PdfBook.part($0) }.map(\.text)
  }

  /// The app and the training scripts must see the same facts and come to the same answers.
  func testSameAnswersAsInTraining() throws {
    let file = ProcessInfo.processInfo.environment["CLEANER_PARITY"].map { URL(fileURLWithPath: $0) }
      ?? Repo.root.appendingPathComponent("app/src/test/resources/cleaner-answers.json")
    let books = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [[String: Any]])
    var lines = 0
    for book in books {
      let name = book["book"] as? String ?? ""
      let saved = try XCTUnwrap(book["pages"] as? [[String: Any]])
      let pages = try saved.map { try load($0) }
      for (p, x) in zip(saved, Cleaner.facts(pages)) {
        let number = p["page"] as? Int ?? -1
        let want = try XCTUnwrap(p["facts"] as? [[Double]])
        XCTAssertEqual(want.count, x.count)
        if want.count != x.count { continue }
        for k in x.indices {
          for q in x[k].indices {
            XCTAssertEqual(want[k][q], Double(x[k][q]), accuracy: 2e-3, "\(name) page \(number) line \(k) fact \(q)")
          }
        }
        XCTAssertEqual(p["kinds"] as? [Int], Cleaner.decide(cleaner.net(x)), "\(name) \(number)")
        lines += x.count
      }
    }
    XCTAssertGreaterThan(lines, 100)
  }

  private func load(_ p: [String: Any]) throws -> Page {
    let saved = try XCTUnwrap(p["lines"] as? [[String: Any]])
    let l = try saved.map { x -> Line in
      try Line(XCTUnwrap(x["box"] as? [Int]), XCTUnwrap(x["text"] as? String), "")
    }
    let r = try XCTUnwrap(p["rules"] as? [[Double]])
    return try Page("", XCTUnwrap(p["w"] as? Int), XCTUnwrap(p["h"] as? Int), l, Array(l.indices), [], [], rules: r)
  }

  private let wordList = "در آن روزگار مردم شهر هر صبح به بازار می‌رفتند و خبرهای تازه را از هم می‌پرسیدند".split(" ")
  private func filler(_ k: Int) -> String { (0..<12).map { wordList[(k * 5 + $0) % wordList.count] }.joined(separator: " ") }

  /// Pages whose last sentence goes on over the page, with a header, a page number and a footnote between its halves.
  private func book(_ n: Int, _ end: String, _ short: Bool, _ next: String, _ indent: Bool) -> [Page] {
    let digits = "۰۱۲۳۴۵۶۷۸۹".chars
    return (0..<n).map { i -> Page in
      var body = (0..<20).map { k in line(filler(i * 20 + k), 200 + 50 * k) }
      body[0] = line(next + " " + filler(7 * i + 3), 200, 100, indent ? 860 : 900, true)  // the page rules take every first line for a new paragraph here
      body[19] = line((short ? "" : filler(3 * i + 1)) + " " + end, 1150, short ? 600 : 100)
      let all = [line("سفرنامهٔ شهر", 60, 420, 580)] + body + [
        line("۱- نگاه کنید به کتاب دیگر همین نویسنده، ص ۴۵.", 1290, 400),
        line(String(chars: [digits[2], digits[i]]), 1420, 480, 520),
      ]
      return page(all, rules: [[0.6, 0.9, 0.83]])
    }
  }

  func testAQuotationSetInIsOneParagraph() {
    let quote = [200, 202, 198, 500, 201, 640].enumerated().map { i, x0 in line("سطر نقل قول شماره \(i)", 400 + 50 * i, x0, 800, true) }
    let p = page([line("متن کتاب", 200, 100, 900), line("که تا لبه می‌رود", 250, 100, 900)] + quote)
    Paragraphs.mend([p])
    XCTAssertEqual([true, false, false, false, true, false], quote.map(\.start))  // new only after the short line
    let said = (0..<4).map { line("«گفت و گو \($0).»", 400 + 50 * $0, 200, 800, true) }
    Paragraphs.mend([page([line("متن کتاب", 200), line("که تا لبه می‌رود", 250)] + said)])
    XCTAssertTrue(said.allSatisfy(\.start))
    let talk = [200, 500, 640, 400, 720].enumerated().map { i, x0 in line("گفت و گو \(i)", 400 + 50 * i, x0, 850, true) }
    Paragraphs.mend([page([line("متن کتاب", 200, 100, 900)] + talk)])
    XCTAssertTrue(talk.allSatisfy(\.start))
  }

  func testTwoLinesOfALetterAtTheFootOfAPage() {
    let next = line("سه چهار روزه تمام بشود", 350, 100, 800, true)
    Paragraphs.mend([page([line("متن کتاب", 200), line("که تا لبه می‌رود.", 250), line("خیال می‌کرد کارش شاید", 300, 100, 800, true), next])])
    XCTAssertFalse(next.start)
  }

  func testAHeaderUnderAStampIsFoundByItsPageNumber() {
    let heads = (0..<3).map { line("۱۲\($0 + 2) / نام کتاب", 90, 700, 900, true) }
    let pages = heads.map { page([$0, line("متن کتاب", 200, 100, 900), line("که ادامه دارد", 250, 100, 900)]) }
    cleaner.mark(pages)
    XCTAssertTrue(heads.allSatisfy { $0.role == .HEADER })
    XCTAssertEqual(6, pages.reduce(0) { sum, p in sum + p.lines.filter { $0.role == .BODY }.count })
  }

  func testASentenceGoesOnOverThePage() {
    let t = heard(book(6, "او آهسته به سوی پنجرهٔ بزرگ۱", false, "رفت و بیرون را نگاه کرد", false)).joined(separator: "\n")
    XCTAssertEqual(5, Rx("پنجرهٔ بزرگ رفت و بیرون").findAll(t).count, t)
    for junk in ["سفرنامهٔ شهر", "نگاه کنید", "۲۳"] { XCTAssertFalse(t.has(junk), "\(junk) is read aloud") }
  }

  func testANoteNumberBetweenTwoWordsLeavesASpace() {
    let t = heard(book(6, "او آهسته به سوی دیوار۱بلند", false, "رفت و بیرون را نگاه کرد", false)).joined(separator: "\n")
    XCTAssertTrue(t.has("دیوار بلند رفت"), t)
  }

  func testANewParagraphOnANewPageStaysNew() {
    let t = heard(book(6, "و دیگر هیچ نگفت.", true, "صبح روز بعد همه چیز عوض شده بود و مردم", true)).joined(separator: "\n")
    XCTAssertTrue(Rx("نگفت\\. صبح").findAll(t).isEmpty)
  }

  func testNoTextFollowsAFootnote() {
    let text: [Float] = [0.9, 0.05, 0.05]
    let note: [Float] = [0.1, 0.05, 0.85]
    let unsure: [Float] = [0.6, 0.05, 0.35]
    let number: [Float] = [0.05, 0.9, 0.05]
    XCTAssertEqual([0, 0, 2, 2, 2, 1], Cleaner.decide([text, text, note, unsure, note, number]))
  }

  func testAHeadingIsNotJoinedToItsParagraph() {
    let y = (0..<14).map { 200 + 50 * $0 + ($0 >= 6 ? 30 : 0) }
    let lines = y.enumerated().map { k, v in
      line(k == 6 ? "شکل‌گیری طبقات جدید اجتماعی و رشد طبقهٔ متوسط در آن دوره" : filler(k), v, k == 6 ? 150 : 100)
    }
    Paragraphs.mend([page(lines)])
    XCTAssertEqual([6, 7], lines.indices.filter { lines[$0].start })
  }

  func testADedicationIsNotJoinedToTheStory() {
    let story = (0..<12).map { line(filler($0), 200 + 50 * $0) }
    Paragraphs.mend([page([line("تقدیم به مادرم", 500, 400, 600)]), page(story)])
    XCTAssertTrue(story[0].start)
  }
}
