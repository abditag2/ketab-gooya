import XCTest
@testable import KetabCore

final class EpubTextTests: XCTestCase {
  private let chapters = [
    Chapter("فصل اول (۱)", ["فصل اول", "سلام <دنیا> & \"ما\""]), Chapter("فصل اول (۲)", ["ادامه\u{01} دارد"]),
    Chapter("فصل دوم", ["فصل دوم", "پایان"]), Chapter("بخش ۳", ["بی‌عنوان"]),
  ]

  func testPiecesOfAChapterAreJoined() {
    XCTAssertEqual(["فصل اول", "فصل دوم", "بخش ۳"], Epub.whole(chapters).map(\.title))
    XCTAssertEqual(3, Epub.whole(chapters)[0].paragraphs.count)
    // a printed title that ends like a piece is left alone
    XCTAssertEqual(["نامه (۲)"], Epub.whole([Chapter("نامه (۲)", ["متن"])]).map(\.title))
  }

  func testWrittenBookIsValidAndReadsBack() throws {
    let f = Repo.out.appendingPathComponent("book.epub")
    try Epub.write(id: "4b8c7f0e-0000-4000-8000-000000000001", title: "نام & <کتاب>", chapters: chapters, cover: nil).write(to: f)
    let z = try Zip.Reader(f)
    XCTAssertEqual("mimetype", z.entries[0].name)
    XCTAssertEqual(0, z.entries[0].method)
    XCTAssertEqual("application/epub+zip", try z.read("mimetype", limit: 100).map { String(decoding: $0, as: UTF8.self) })
    for e in z.entries where ["xml", "xhtml", "opf", "ncx"].contains(e.name.substringAfterLast(".")) {
      let data = try XCTUnwrap(z.read(e.name, limit: 1 << 20))
      let parser = XMLParser(data: data)
      XCTAssertTrue(parser.parse(), "\(e.name): \(String(describing: parser.parserError))")
    }
    XCTAssertEqual(["فصل اول", "سلام <دنیا> & \"ما\"", "ادامه دارد", "فصل دوم", "پایان", "بخش ۳", "بی‌عنوان"], try TextFiles.epub(f).map(\.text))
  }
}
