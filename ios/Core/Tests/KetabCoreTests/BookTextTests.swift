import XCTest
@testable import KetabCore

final class BookTextTests: XCTestCase {
  func testFootnoteMarksGoAway() {
    XCTAssertEqual("این کتاب مهم است.", SpeechText.clean("این کتاب۱ مهم (۲) است[۳]."))
    XCTAssertEqual("این واژه مهم است.", SpeechText.clean("این واژه* مهم است."))
    XCTAssertEqual("خونه\u{200c}ی تو بود", SpeechText.clean("خونة تو بود"))
    XCTAssertEqual("دایرة المعارف", SpeechText.clean("دایرة المعارف"))
  }

  func testRealNumbersStay() {
    XCTAssertEqual("در سال ۱۳۵۷ بود", SpeechText.clean("در سال ۱۳۵۷ بود"))
    XCTAssertEqual("جمعیت ۱۲۵۰۰ نفر", SpeechText.clean("جمعیت ۱۲٬۵۰۰ نفر"))
    XCTAssertEqual("صفحه ۱۲ تا ۱۵", SpeechText.clean("ص. ۱۲-۱۵"))
  }

  func testPersianDatesAreSaid() {
    XCTAssertEqual("روز ۱۲ مرداد ۱۴۰۲ بود", SpeechText.clean("روز ۱۴۰۲/۰۵/۱۲ بود"))
    XCTAssertEqual("روز ۱۲ مرداد ۱۴۰۲ بود", SpeechText.clean("روز ۱۲/۰۵/۱۴۰۲ بود"))
  }

  func testBrokenVerbPrefixIsJoined() {
    XCTAssertEqual("او می\u{200c}رود و نمی\u{200c}آید", SpeechText.clean("او می رود و نمی آید"))
  }

  func testNumbersBecomeWords() {
    XCTAssertEqual("بیست و پنج سال", PersianTextNormalizer.normalize("۲۵ سال"))
    XCTAssertEqual("هزار و سیصد و پانزده", PersianTextNormalizer.intToPersian(1315))
    XCTAssertEqual("چهارده و سی دقیقه", PersianTextNormalizer.convertNumbersToPersian("14:30"))
    XCTAssertEqual("سه ممیز پنج", PersianTextNormalizer.convertNumbersToPersian("۳.۵"))
    XCTAssertEqual("هشتاد و پنج درصد", PersianTextNormalizer.convertNumbersToPersian("85%"))
  }

  func testUtterancesAreShortAndLoseNothing() {
    let text = (1...60).map { "کلمه‌ی بلند شماره‌ی دیگر" + ($0 % 7 == 0 ? "،" : "") }.joined(separator: " ") + "."
    let u = SpeechText.utterances(text)
    XCTAssertTrue(u.allSatisfy { $0.text.length <= 200 && $0.text.lastChar!.isIn("،.") })  // cut only where there is a mark
    XCTAssertEqual(text.replace(" ", ""), u.map(\.text).joined().replace(" ", ""))
    XCTAssertEqual(750, u.last?.pauseMs)
  }

  func testSentencesEndAlsoWithoutASpace() {
    func said(_ s: String) -> [String] { SpeechText.utterances(s).map(\.text) }
    XCTAssertEqual(["انتخاب دیگه ای نداری.", "تو هنوز دانشجویی.", "مدرکت رو هواست."], said("انتخاب دیگه ای نداری.تو هنوز دانشجویی.مدرکت رو هواست."))
    XCTAssertEqual(["رفت؟", "گفتم نه."], said("رفت؟»گفتم نه."))
    // an ellipsis is a breath inside the utterance
    XCTAssertEqual(["دلم آشوب شد... بهم خورد... از این ترس."], said("دلم آشوب شد...بهم خورد...از این ترس."))
    // single letters and numbers are left alone
    XCTAssertEqual(["م.ا.به‌آذین آمد."], said("م.ا.به‌آذین آمد."))
    XCTAssertEqual(["ساعت ۴.۵ بود."], said("ساعت ۴.۵ بود."))
    XCTAssertEqual(["سلام"], said("_سلام"))
  }

  func testLunarYears() {
    for s in ["سال ۶۶۸ هـق بود", "سال ۶۶۸ ه ـق بود", "سال ۶۶۸ ه ق بود", "سال ۶۶۸ هـ.ق بود"] { XCTAssertEqual("سال ۶۶۸ هجری قمری بود", SpeechText.clean(s)) }
    XCTAssertEqual("هق هق گریه", SpeechText.clean("هق هق گریه"))
  }

  func testAHugeClauseIsCutBeforeANewThought() {
    let text = String(repeating: "او رفت و برگشت کنار پنجره ", count: 40).trim()
    let u = SpeechText.utterances(text)
    XCTAssertTrue(u.count > 2 && u.dropFirst().allSatisfy { $0.text.startsWith("و ") } && u.dropLast().allSatisfy { $0.pauseMs < 50 })
    XCTAssertEqual(text, u.map(\.text).joined(separator: " "))
  }

  private let long = String(repeating: "متن ", count: 300)

  func testChaptersSplitAtHeadingsAndByLength() {
    let c = Chapters.of([.title("فصل اول"), .paragraph(long), .title("فصل دوم"), .paragraph(long)])
    XCTAssertEqual(["فصل اول", "فصل دوم"], c.map(\.title))
    let big = Chapters.of([Part](repeating: .paragraph(long), count: 100))
    XCTAssertTrue(big.count > 3)
    XCTAssertEqual("بخش ۱", big.first?.title)
    XCTAssertEqual(100, big.reduce(0) { $0 + $1.paragraphs.count })
  }

  func testShortFrontMatterJoinsTheNextChapter() {
    let c = Chapters.of([.title("بوف کور"), .title("صادق هدایت"), .paragraph(long)])
    XCTAssertEqual(1, c.count)
    XCTAssertEqual("بوف کور", c[0].title)
  }

  func testTxtInOldEncoding() throws {
    let parts = TextFiles.txt(try XCTUnwrap("فصل اول\nسلام دنيا".data(using: TextFiles.windows1256)))
    XCTAssertEqual(parts[0], .title("فصل اول"))
    XCTAssertEqual("سلام دنيا", parts[1].text)
  }

  func testTxtWithBlankLinesWrapsParagraphs() {
    let parts = TextFiles.txt(Data("\u{FEFF}فصل اول\n\nباران از سر شب\nمی‌بارید.\n\nمریم پنجره را بست.\n".utf8))
    XCTAssertEqual(parts, [.title("فصل اول"), .paragraph("باران از سر شب می‌بارید."), .paragraph("مریم پنجره را بست.")])
  }

  func testHtmlDropsNotesAndKeepsHeadings() {
    let parts = TextFiles.html("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.1//EN\" \"x.dtd\">\n<html><head><title>x</title></head><body><h1>فصل&nbsp;یک</h1><p>سلام<sup>1</sup> <b>دنیا</b> &amp; ما</p><aside>پانویس</aside></body></html>")
    XCTAssertEqual(parts, [.title("فصل یک"), .paragraph("سلام دنیا & ما")])
  }

  func testEpubFollowsTheSpine() throws {
    let f = Repo.temp("book.epub")
    var z = Zip.Writer()
    func add(_ name: String, _ s: String) { z.add(name, Data(s.utf8)) }
    add("META-INF/container.xml", "<container><rootfiles><rootfile full-path='OEBPS/c.opf'/></rootfiles></container>")
    add("OEBPS/c.opf", "<package><manifest><item id=\"b\" href=\"two%20x.xhtml\"/><item href=\"one.xhtml\" id=\"a\"/><item id=\"n\" href=\"nav.xhtml\" properties=\"nav\"/></manifest><spine><itemref idref=\"n\"/><itemref idref=\"a\"/><itemref idref=\"b\"/></spine></package>")
    add("OEBPS/one.xhtml", "<body><p>اول</p></body>")
    add("OEBPS/two x.xhtml", "<body><p>دوم</p></body>")
    add("OEBPS/nav.xhtml", "<body><p>فهرست</p></body>")
    add("OEBPS/long.xhtml", "<body>" + String(repeating: "<p>متن بلند برای فشرده شدن</p>", count: 200) + "</body>")
    try z.finish().write(to: f)
    XCTAssertEqual(["اول", "دوم"], try TextFiles.epub(f).map(\.text))
    // a packed entry comes back as it was
    XCTAssertEqual(200, try Zip.Reader(f).read("OEBPS/long.xhtml", limit: 1 << 20).map { TextFiles.html(TextFiles.decode($0)).count })
    XCTAssertFalse(TextFiles.isHeading("فصل بهار آمد."))
    try FileManager.default.removeItem(at: f)
  }

  func testLongChapterIsCutInNumberedPieces() {
    var parts: [Part] = [.title("فصل اول")]
    parts += [Part](repeating: .paragraph(long), count: 45)
    parts += [.title("فصل دوم"), .paragraph(long)]
    let c = Chapters.of(parts)
    XCTAssertEqual(["فصل اول (۱)", "فصل اول (۲)", "فصل اول (۳)", "فصل دوم"], c.map(\.title))
    XCTAssertTrue(c.allSatisfy { $0.letters <= Chapters.MAX_CHARS })
  }

  func testDraftGoesOnAfterAStop() throws {
    let parts: [Part] = (1...9).flatMap { i -> [Part] in [.title("فصل \(i)"), .paragraph(long), .paragraph(long)] }
    let file = Repo.temp("draft.json")
    let pages = stride(from: 0, to: parts.count, by: 2).map { Array(parts[$0..<min($0 + 2, parts.count)]) }
    for (page, some) in pages.enumerated() { try Draft(file).add(some, nextPage: page + 1, last: page == pages.count - 1) }  // a new object each time
    let d = Draft(file)
    XCTAssertEqual(Chapters.of(parts), d.chapters)
    XCTAssertTrue(d.complete)
    try FileManager.default.removeItem(at: file)
  }

  func testImprintPagesAreLeftOut() {
    func page(_ t: String...) -> [Part] { t.map { .paragraph($0) } }
    let story = page(String(repeating: "تاکسی می‌ایستد. راننده با لهجه‌ی هندی‌اش چیزی می‌گوید. متوجه منظورش نمی‌شوم. ", count: 8))
    let pages = [
      page("ناپیدایی", "امین انصاری"), page("چاپ اول: لندن ۱۳۹۵", "شابک: ۵-۳۶"),
      page(String(repeating: "این کتاب توسط نشر نوگام به چاپ رسیده است. ", count: 15)), page("علی", "رضا", "مریم"), story, story,
    ]
    XCTAssertEqual(4, FrontMatter.end(pages, all: false))
    XCTAssertNil(FrontMatter.end(Array(pages.prefix(4)), all: false))  // must read on
    XCTAssertEqual(0, FrontMatter.end(Array(pages.prefix(4)), all: true))  // a book of such pages only is read whole
  }

  func testNumberedHeadingsAreKnownWithoutLayout() {
    for t in ["فصل اول", "بخش ۳", "باب بیست و یکم", "فصل هفدهم", "گفتار دوم"] { XCTAssertTrue(TextFiles.isNumberedHeading(t), t) }
    for t in ["بخش بزرگی از زندگی", "فصل اول بود", "باب میل او", "فصل"] { XCTAssertFalse(TextFiles.isNumberedHeading(t), t) }
  }

  func testAShortFirstPageIsNotFrontMatter() {
    let page: [Part] = [.title("فصل اول"), .paragraph(String(repeating: "باران از سر شب می‌بارید و کوچه‌های بندر خالی بود. ", count: 3))]
    XCTAssertEqual(1, FrontMatter.end([[.paragraph("چراغ‌های بندر")], page], all: false))
  }

  func testWithoutHeadingsTheFirstPartsAreShort() {
    let c = Chapters.of([Part](repeating: .paragraph(String(repeating: "متن ", count: 100)), count: 100))
    XCTAssertTrue(c[0].letters <= 6000 && (6001...12_000).contains(c[1].letters) && c[2].letters > 12_000)
  }

  func testMisreadHeadersAreStillAlike() {
    XCTAssertTrue(Cleaner.alike("امینانصاری", "امینانصارى"))
    XCTAssertFalse(Cleaner.alike("امینانصاری", "تاکسیمیایستد"))
    XCTAssertFalse(Cleaner.alike("بله", "خیر"))
  }

  func testListsOfSourcesAreSkipped() {
    func heard(_ p: Part...) -> [String] { Chapters.of(p).flatMap(\.paragraphs) }
    let text = Part.paragraph(String(repeating: "در آن روزگار مردم شهر هر صبح به بازار می‌رفتند و خبرهای تازه را از هم می‌پرسیدند. ", count: 3))
    let source = Part.paragraph(String(repeating: "یزدی، شرف‌الدین علی، (۱۳۳۶)، ظفرنامه، تصحیح محمد عباسی، تهران: امیرکبیر. ", count: 3))
    let english = Part.paragraph("Roberts, C. ed.: Syria and Iran, Three Studies in Medieval Ceramics, Oxford.")
    for head in ["منابع و مآخذ", "منابع:", "۵. کتاب‌نامه", "Sources Transliteration", "References"] {
      let next = Part.title("گفتار دوم")
      XCTAssertEqual([text.text.trim(), next.text, text.text.trim()], heard(text, .paragraph(head), source, english, next, text), head)
      XCTAssertEqual([text.text.trim(), text.text.trim()], heard(text, .title(head), source, english, text), head)  // the next heading was missed
    }
    let s = Part.paragraph("منابع آب این منطقه رو به پایان است.")
    XCTAssertEqual([s.text, source.text.trim()], heard(s, source))
  }

  func testCaptionsAreSkipped() {
    let t = ["تصویر ۱ نشان می‌دهد که این کاشی از آنِ قرن هفتم است.", "تصویر ۱ـ کاشی زرین فام نقش برجسته به رنگ مسی، کاشان", "(منبع: نگارنده)", "جدول ۲: شمار کتاب‌ها"]
    XCTAssertEqual(Array(t.prefix(1)), Chapters.of(t.map { .paragraph($0) }).flatMap(\.paragraphs))
  }

  func testABareNumberIsAChapter() {
    let c = Chapters.of([.title("۲۰"), .paragraph(long), .title("- ۲۱ -"), .paragraph(long)])
    XCTAssertEqual(["فصل ۲۰", "فصل ۲۱"], c.map(\.title))
    XCTAssertEqual("فصل ۲۰", c[0].paragraphs[0])
  }

  func testAddressesAreNotSaid() {
    XCTAssertEqual("کانال ما را ببینید.", SpeechText.clean("کانال ما telegram.me/some_novels را ببینید."))
    XCTAssertEqual("رمان نو", SpeechText.clean("رمان نو @some_novels www.example.ir"))
  }
}
