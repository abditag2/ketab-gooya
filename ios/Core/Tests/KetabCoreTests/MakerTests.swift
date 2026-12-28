import XCTest
@testable import KetabCore

/// A whole book, from a text file to chapters that can be played, with the real voice.
final class MakerTests: XCTestCase {
  private var base = Repo.temp("maker")

  override func setUpWithError() throws {
    try Repo.needModels()
  }

  override func tearDown() {
    try? FileManager.default.removeItem(at: base)
  }

  private func wait(_ seconds: Double, _ what: String, until done: () -> Bool) {
    let end = Date().addingTimeInterval(seconds)
    while !done() && Date() < end { Thread.sleep(forTimeInterval: 0.05) }
    XCTAssertTrue(done(), what)
  }

  func testATextBookBecomesAudioAndGoesOnAfterAStop() async throws {
    let first = "باران از سر شب می‌بارید و کوچه‌های بندر خالی بود. مریم پنجره را بست و کنار چراغ نشست. نامه هنوز روی میز بود."
    let text = "فصل اول\n" + String(repeating: first + "\n", count: 6) + "فصل دوم\nصبح که شد، باران بند آمده بود. مریم نامه را برداشت و به بندر رفت."
    let library = Library(base)
    let book = try library.add("بندر.txt") { try Data(text.utf8).write(to: $0) }
    let maker = Maker(library: library, models: Repo.models, lexicon: Repo.lexicon)
    let start = Date()
    maker.start(book.id)

    // stopped in the middle of the first chapter: what was said is kept
    let notes = URL(fileURLWithPath: library.audio(book.id, 0).path + ".takes")
    wait(120, "the first sentences") { ((try? String(contentsOf: notes, encoding: .utf8)) ?? "").countChars { $0 == "\n" } >= 4 }
    maker.stop(book.id)
    wait(60, "the maker stops") { !maker.isActive }
    XCTAssertEqual(.STOPPED, library.book(book.id)?.stage)
    XCTAssertEqual([], library.book(book.id)?.ready)
    let kept = try String(contentsOf: notes, encoding: .utf8).lines().dropFirst().filter { !$0.isEmpty }
    XCTAssertGreaterThanOrEqual(kept.count, 3)

    // and it goes on from there
    maker.start(book.id)
    wait(600, "the book is made") { library.book(book.id)?.working == false }
    let made = try XCTUnwrap(library.book(book.id))
    XCTAssertEqual(.DONE, made.stage, made.error)
    XCTAssertEqual(["فصل اول", "فصل دوم"], made.chapters.map(\.title))
    XCTAssertEqual(1, made.progress)
    let seconds = made.chapters.reduce(0) { $0 + $1.seconds }
    print(String(format: "book: %.1f s of speech made in %.1f s", seconds, Date().timeIntervalSince(start)))

    for (i, chapter) in made.chapters.enumerated() {
      let file = library.audio(book.id, i)
      XCTAssertEqual(chapter.seconds, try AudioFile.seconds(file), accuracy: 0.2)
      let said = library.text(book.id, i)
      let wanted = Chapters.of(TextFiles.txt(Data(text.utf8)))[i].paragraphs.flatMap(SpeechText.utterances).map(\.text)
      XCTAssertEqual(wanted, said.map(\.text))  // every sentence once, also those from before the stop
      XCTAssertEqual(said.map(\.at), said.map(\.at).sorted())
      let last = try XCTUnwrap(said.last)
      XCTAssertLessThan(Double(last.at) / 1000, chapter.seconds)
      XCTAssertEqual(Array(kept.prefix(i == 0 ? kept.count : 0)), Array(try String(contentsOf: library.spoken(book.id, i), encoding: .utf8).lines().prefix(i == 0 ? kept.count : 0)))
      XCTAssertFalse(FileManager.default.fileExists(atPath: file.path + ".pcm"))
    }
    // about 14 letters a second: the first chapter has some 660 letters
    XCTAssertTrue((30...90).contains(made.chapters[0].seconds), "\(made.chapters[0].seconds)")

    // saved for other apps: each chapter, and the whole book as one file
    let each = try await library.export(made, oneFile: false)
    XCTAssertEqual(["001 - فصل اول.m4a", "002 - فصل دوم.m4a"], each.map(\.lastPathComponent))
    let whole = try await library.export(made, oneFile: true)
    XCTAssertEqual(seconds, try AudioFile.seconds(whole[0]), accuracy: 0.3)
    let size = try Data(contentsOf: whole[0]).count
    print(String(format: "book.m4a: %d bytes, %.0f kbit/s", size, Double(size) * 8 / seconds / 1000))
    XCTAssertTrue((20_000...120_000).contains(Double(size) * 8 / seconds), "the audio file has an odd size")
    try? FileManager.default.removeItem(at: Repo.out.appendingPathComponent("book.m4a"))
    try FileManager.default.copyItem(at: whole[0], to: Repo.out.appendingPathComponent("book.m4a"))
  }

  /// A PDF of one page, the third of the sample book: its lines are read from the picture of the page, then spoken.
  func testAPageOfAPdfIsReadAndSpoken() throws {
    let library = Library(base)
    let book = try library.add("یک صفحه.pdf") { try PdfPagesTests.writePage(3, $0) }
    XCTAssertEqual("pdf", book.kind)
    let maker = Maker(library: library, models: Repo.models, lexicon: Repo.lexicon, cleaner: Repo.cleaner)
    let start = Date()
    maker.start(book.id)
    wait(900, "the book is made") { library.book(book.id)?.working == false }
    let made = try XCTUnwrap(library.book(book.id))
    XCTAssertEqual(.DONE, made.stage, made.error)
    XCTAssertEqual(1, made.progress)
    XCTAssertEqual(1, made.chapters.count)
    guard let chapter = made.chapters.first else { return }
    let said = library.text(book.id, 0).map(\.text).joined(separator: " ")
    for words in ["پیرمرد خوابید", "چراغ را خاموش نکنید", "از دور آن را"] { XCTAssertTrue(said.has(words), said) }
    XCTAssertTrue(chapter.ready)
    XCTAssertEqual(chapter.seconds, try AudioFile.seconds(library.audio(book.id, 0)), accuracy: 0.2)
    XCTAssertGreaterThan(chapter.seconds, 5)
    print(String(format: "pdf page: %.0f s of speech, read and made in %.0f s", chapter.seconds, Date().timeIntervalSince(start)))
  }

  #if targetEnvironment(simulator)
    private static let simulator = true
  #else
    private static let simulator = false
  #endif

  /// The whole sample book: pages are read, a chapter is spoken, more pages are read, and so on to the end.
  func testAPdfBookIsReadFromItsPagesAndSpoken() throws {
    try XCTSkipIf(MakerTests.simulator, "five minutes of speech take too long in a simulator; `swift test` on a Mac runs this")
    let library = Library(base)
    let pdf = Repo.root.appendingPathComponent("tests/books/sample.pdf")
    let book = try library.add("چراغ‌های بندر.pdf") { try FileManager.default.copyItem(at: pdf, to: $0) }
    XCTAssertEqual("pdf", book.kind)
    let maker = Maker(library: library, models: Repo.models, lexicon: Repo.lexicon, cleaner: Repo.cleaner)
    let start = Date()
    maker.start(book.id)
    // the first chapter can be heard while the later pages are still to be read
    wait(900, "the first chapter") { library.book(book.id).map { !$0.ready.isEmpty || !$0.working } ?? true }
    print(String(format: "pdf book: the first chapter after %.0f s", Date().timeIntervalSince(start)))
    wait(1800, "the book is made") { library.book(book.id)?.working == false }
    let made = try XCTUnwrap(library.book(book.id))
    XCTAssertEqual(.DONE, made.stage, made.error)
    XCTAssertEqual(1, made.progress)
    let draft = Draft(library.textDir(book.id).appendingPathComponent("chapters.json"))
    XCTAssertTrue(draft.complete)
    XCTAssertEqual(11, draft.nextPage)
    XCTAssertEqual(["فصل اول", "فصل دوم", "فصل سوم", "فصل چهارم"], made.chapters.map(\.title))
    XCTAssertEqual(draft.chapters.map(\.title), made.chapters.map(\.title))
    for (i, chapter) in made.chapters.enumerated() {
      XCTAssertTrue(chapter.ready)
      XCTAssertEqual(chapter.seconds, try AudioFile.seconds(library.audio(book.id, i)), accuracy: 0.2)
      XCTAssertGreaterThan(chapter.seconds, 20)
      XCTAssertFalse(library.text(book.id, i).isEmpty)
    }
    let seconds = made.chapters.reduce(0) { $0 + $1.seconds }
    print(String(format: "pdf book: %.0f s of speech, read and made in %.0f s", seconds, Date().timeIntervalSince(start)))
  }

  func testALockedPdfFailsInPersian() throws {
    let library = Library(base)
    let book = try library.add("locked.pdf") { try PdfPagesTests.write($0, password: "secret") }
    XCTAssertEqual("pdf", book.kind)
    let maker = Maker(library: library, models: Repo.models, lexicon: Repo.lexicon, cleaner: Repo.cleaner)
    maker.start(book.id)
    wait(60, "the maker gives up") { library.book(book.id)?.working == false }
    XCTAssertEqual(.FAILED, library.book(book.id)?.stage)
    XCTAssertEqual("این PDF رمز دارد. اول رمزش را بردارید.", library.book(book.id)?.error)
  }

  func testAFileWithoutTextFailsInPersian() throws {
    let library = Library(base)
    let book = try library.add("empty.txt") { try Data("...\n---\n".utf8).write(to: $0) }
    let maker = Maker(library: library, models: Repo.models, lexicon: Repo.lexicon)
    maker.start(book.id)
    wait(60, "the maker gives up") { library.book(book.id)?.working == false }
    XCTAssertEqual(.FAILED, library.book(book.id)?.stage)
    XCTAssertEqual("در این کتاب متنی پیدا نشد.", library.book(book.id)?.error)
  }
}
