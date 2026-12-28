import XCTest
@testable import KetabCore

final class LibraryTests: XCTestCase {
  private var base = Repo.temp("library")
  private let sample = Repo.root.appendingPathComponent("app/src/main/assets/sample")

  override func tearDown() {
    try? FileManager.default.removeItem(at: base)
  }

  private func add(_ library: Library, _ name: String, _ text: String) throws -> Book {
    try library.add(name) { try Data(text.utf8).write(to: $0) }
  }

  func testTheSampleStoryIsThereOnce() {
    let first = Library(base, sample: sample)
    let story = first.book(Library.SAMPLE)
    XCTAssertEqual("نامه‌ی ناخدا", story?.title)
    XCTAssertEqual(.DONE, story?.stage)
    XCTAssertEqual(4, story?.ready.count)
    XCTAssertTrue(FileManager.default.fileExists(atPath: first.audio(Library.SAMPLE, 3).path))
    XCTAssertEqual("باران از سر شب می‌بارید و کوچه‌های بندر خالی بود.", first.text(Library.SAMPLE, 0)[1].text)
    XCTAssertTrue(first.text(Library.SAMPLE, 0)[0].endsParagraph)
    first.delete(Library.SAMPLE)
    XCTAssertTrue(Library(base, sample: sample).all.isEmpty)  // who deletes it does not get it again
  }

  func testBooksAreKeptAndKnownAgain() throws {
    let library = Library(base)
    let book = try add(library, "نامه_ی-ناخدا.txt", "فصل اول\nسلام.")
    XCTAssertEqual("نامه ی ناخدا", book.title)
    XCTAssertEqual("txt", book.kind)
    XCTAssertEqual(book.id, try add(library, "other name.txt", "فصل اول\nسلام.").id)  // the same file is the same book
    XCTAssertEqual(1, library.all.count)
    library.update(book.id) {
      $0.stage = .STOPPED
      $0.chapters = [AudioChapter("فصل اول", 12.5, true), AudioChapter("فصل دوم", 0, false)]
      $0.from = "abc"
    }
    let again = Library(base).book(book.id)
    XCTAssertEqual(library.book(book.id), again)
    XCTAssertEqual(1, again?.ready.count)
  }

  func testOtherFilesAreRefusedInPersian() {
    let library = Library(base)
    XCTAssertThrowsError(try add(library, "photo.jpg", "JFIF")) { XCTAssertEqual(Failure("فقط PDF، EPUB و TXT پشتیبانی می‌شود."), $0 as? Failure) }
    XCTAssertThrowsError(try add(library, "empty.txt", "")) { XCTAssertEqual(Failure("این فایل خالی است."), $0 as? Failure) }
    XCTAssertTrue(library.all.isEmpty)
    XCTAssertEqual("pdf", try add(library, "scan", "%PDF-1.7\n").kind)
  }

  func testCorrectionsAreRemembered() {
    Library(base).correct(" ژاله ", "پروانه")
    XCTAssertEqual(["ژاله": "پروانه"], Library(base).fixes)
    Library(base).correct("ژاله", nil)
    XCTAssertEqual([:], Library(base).fixes)
  }

  func testNewHereThreeTimes() {
    XCTAssertEqual([true, true, true, false], (0..<4).map { _ in Library(base).isNewHere() })
  }

  func testATextBookIsSavedAsEpub() throws {
    let library = Library(base)
    let book = try add(library, "کتاب: من?.txt", "فصل اول\nسلام دنیا.\nفصل دوم\nپایان.")
    let epub = try XCTUnwrap(library.saveEpub(book) { Covers.jacket($0) })
    XCTAssertEqual("کتاب  من.epub", epub.lastPathComponent)
    XCTAssertEqual(["فصل اول", "سلام دنیا.", "فصل دوم", "پایان."], try TextFiles.epub(epub).map(\.text))
    XCTAssertNotNil(try Zip.Reader(epub).read("book/cover.png", limit: 1 << 22))
  }

  func testCoversHaveTheColoursOfTheAndroidApp() throws {
    XCTAssertEqual(0x4B5A2A, Covers.color("کتاب"))  // "کتاب".hashCode() is 52360514 in Java
    let png = try XCTUnwrap(Covers.png("نامه‌ی ناخدا"))
    XCTAssertEqual([0x89, 0x50, 0x4E, 0x47], [UInt8](png.prefix(4)))
    try png.write(to: Repo.out.appendingPathComponent("cover-small.png"))
    try XCTUnwrap(Covers.jacket("نامه‌ی ناخدا")).write(to: Repo.out.appendingPathComponent("cover.png"))
  }
}
