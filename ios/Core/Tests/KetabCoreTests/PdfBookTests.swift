import XCTest
@testable import KetabCore

/// The sample book as a PDF, read from the pictures of its pages with the real models, as the maker reads it.
final class PdfBookTests: XCTestCase {
  private var work = Repo.temp("pdf")

  override func setUpWithError() throws {
    try Repo.needModels()
  }

  override func tearDown() {
    // what was read of each page, also when the test failed on the way
    let pages = Repo.out.appendingPathComponent("sample-pdf-pages")
    try? FileManager.default.removeItem(at: pages)
    try? FileManager.default.copyItem(at: work.appendingPathComponent("pages"), to: pages)
    try? FileManager.default.removeItem(at: work)
  }

  /// The words of a line as tests/phone/phone.py compares them: joiners and vowel marks dropped, Arabic letters as
  /// their Persian ones.
  private func wordsOf(_ line: String) -> [String] {
    let plain = Rx("[\\u200c\\u200f\\u0640\\u064b-\\u0655]").replace(line, "")
    let same: [Char: Char] = ["ي": "ی", "ك": "ک", "ۀ": "ه", "ة": "ه"]
    return Rx("\(Py.W)+").findAll(plain.mapChars { same[$0] ?? $0 }).map { $0.value }
  }

  /// The places of the words two lists share, in order: a longest common subsequence. (phone.py takes the matching
  /// blocks of Python's difflib, which finds the same or a few words less.)
  private func alike(_ a: [String], _ b: [String]) -> [(Int, Int)] {
    var ids: [String: Int32] = [:]
    func id(_ w: String) -> Int32 {
      if let k = ids[w] { return k }
      ids[w] = Int32(ids.count)
      return Int32(ids.count - 1)
    }
    let x = a.map(id)
    let y = b.map(id)
    let n = x.count
    let m = y.count
    let wide = m + 1
    var best = [Int32](repeating: 0, count: (n + 1) * wide)  // of what is left from i and j on
    for i in stride(from: n - 1, through: 0, by: -1) {
      for j in stride(from: m - 1, through: 0, by: -1) {
        let down: Int32 = best[(i + 1) * wide + j]
        let right: Int32 = best[i * wide + j + 1]
        let both: Int32 = best[(i + 1) * wide + j + 1]
        if x[i] == y[j] { best[i * wide + j] = both + 1 } else { best[i * wide + j] = max(down, right) }
      }
    }
    var out: [(Int, Int)] = []
    var i = 0
    var j = 0
    while i < n && j < m {
      if x[i] == y[j] {
        out.append((i, j))
        i += 1
        j += 1
      } else if best[(i + 1) * wide + j] >= best[i * wide + j + 1] {
        i += 1
      } else {
        j += 1
      }
    }
    return out
  }

  /// Where the seconds of a page go, for whoever wants to read pages faster.
  func testWhereTheTimeOfAPageGoes() throws {
    let models = try PdfBook.models(Repo.models, Maker.threads)
    let pages = try PdfPages(Repo.root.appendingPathComponent("tests/books/sample.pdf"))
    var last = Date()
    var laps: [String] = []
    func lap(_ name: String) {
      laps.append(name + String(format: " %.2f", Date().timeIntervalSince(last)))
      last = Date()
    }
    let (gray, _) = try pages.render(1)
    lap("the picture of the page")
    let found = try models.reader.detectLines(gray)
    lap("finding the lines")
    let boxes: [Box] = Boxes.partOverlaps(found.map { [$0.x0, $0.y0, $0.x1, $0.y1] }, gray)
    let crops: [Gray] = boxes.map { Analyze.lineCrop(gray, $0) }
    lap("cutting them out")
    let cut: [Gray] = crops.flatMap { Preprocess.lineCrops($0, false) }
    lap("their contrast")
    let reads = try models.reader.recognize(cut, crop: false, split: false)
    lap("reading them")
    _ = PrintedLines.find(gray)
    lap("printed lines")
    let det = Analyze.Detections(
      boxes: boxes, texts: reads.map { $0.text }, visuals: reads.map { $0.visual }, confidences: reads.map { $0.confidence }, english: [])
    let page = try Analyze.buildPage("page", gray, det, models.couplets, nil)
    lap("the layout, with the printed lines once more")
    print("pdf: seconds of page 2, of \(boxes.count) lines: " + laps.joined(separator: ", "))
    XCTAssertEqual(boxes.count, page.lines.count)
    XCTAssertGreaterThan(boxes.count, 5)
  }

  func testTheSampleBookIsReadFromItsPages() throws {
    let draft = Draft(work.appendingPathComponent("chapters.json"))
    let book = try PdfBook(Repo.root.appendingPathComponent("tests/books/sample.pdf"), work, cleaner: Repo.cleaner)
    var models: BookModels?
    var total = 0
    var at = -1
    var last = Date()
    var seconds: [Double] = []
    let start = Date()
    var rounds = 0
    while !draft.complete {
      rounds += 1
      XCTAssertLessThan(rounds, 50, "the book does not end")
      if rounds >= 50 { break }
      let more = try book.read(
        draft,
        { () throws -> BookModels in
          if let m = models { return m }
          let m = try PdfBook.models(Repo.models, Maker.threads)
          models = m
          return m
        },
        { done, pages in
          total = pages
          if done > at {  // a page was read since the last call (the first call comes before any page)
            if at >= 0 { seconds.append(Date().timeIntervalSince(last)) }
            at = done
            last = Date()
          }
          return true
        })
      XCTAssertTrue(more)
    }
    models = nil
    let whole = Date().timeIntervalSince(start)
    print("pdf: \(total) pages in \(String(format: "%.1f", whole)) s, \(String(format: "%.2f", whole / Double(max(1, total)))) s a page")
    print("pdf: seconds for each page (the models are loaded with the first): " + seconds.map { String(format: "%.1f", $0) }.joined(separator: " "))

    // what a listener hears: the paragraphs of the chapters, headings among them
    let heard = draft.chapters.flatMap { $0.paragraphs }
    try heard.joined(separator: "\n").write(to: Repo.out.appendingPathComponent("sample-pdf.txt"), atomically: true, encoding: .utf8)

    let sample = try String(contentsOf: Repo.root.appendingPathComponent("tests/books/sample.txt"), encoding: .utf8)
    let want = sample.lines().filter { !$0.isBlank }.map(wordsOf)
    let got = heard.map(wordsOf)
    let a = Array(want.joined())
    let b = Array(got.joined())
    let same = alike(a, b)
    // the differences, as phone.py prints them
    var i = 0
    var j = 0
    for (x, y) in same + [(a.count, b.count)] {
      if x > i || y > j {
        let kind = x == i ? "insert" : (y == j ? "delete" : "replace")
        print("pdf: \(kind): should be \"\(a[i..<x].joined(separator: " "))\", is \"\(b[j..<y].joined(separator: " "))\"")
      }
      i = x + 1
      j = y + 1
    }
    let ratio = 2.0 * Double(same.count) / Double(max(1, a.count + b.count))
    print("pdf: words alike: \(String(format: "%.2f", ratio * 100))% (\(same.count) of \(a.count), read \(b.count)); paragraphs: \(got.count), should be \(want.count)")
    XCTAssertEqual(11, total)
    XCTAssertGreaterThanOrEqual(ratio, 0.99, "words alike")
    XCTAssertLessThanOrEqual(abs(want.count - got.count), 1, "paragraphs")  // one: a page that ends with a sentence may end the paragraph too
  }
}
