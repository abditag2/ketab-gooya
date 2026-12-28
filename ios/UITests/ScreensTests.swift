import CoreGraphics
import XCTest

/// Walks through the app in the simulator and keeps a picture of every screen: in the test's result, and as PNG files
/// in the folder named by KETAB_SHOTS (CI keeps those, so that someone can look at them).
final class ScreensTests: XCTestCase {
  private let app = XCUIApplication()

  override func setUp() {
    continueAfterFailure = false
  }

  private func shot(_ name: String) {
    let png = XCUIScreen.main.screenshot().pngRepresentation
    let attachment = XCTAttachment(data: png, uniformTypeIdentifier: "public.png")
    attachment.name = name
    attachment.lifetime = .keepAlways
    add(attachment)
    if let dir = ProcessInfo.processInfo.environment["KETAB_SHOTS"] {
      try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
      try? png.write(to: URL(fileURLWithPath: dir).appendingPathComponent(name + ".png"))
    }
  }

  private func tap(_ id: String, file: StaticString = #filePath, line: UInt = #line) {
    let button = app.buttons[id].firstMatch
    XCTAssertTrue(button.waitForExistence(timeout: 15), "no button \(id)", file: file, line: line)
    // a sheet that is going away still covers the button for a moment
    let patience = Date().addingTimeInterval(10)
    while !button.isHittable && Date() < patience { usleep(200_000) }
    if button.isHittable { button.tap() } else { button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
  }

  /// Waits for these words on the screen, whatever shows them.
  private func see(_ text: String, _ seconds: Double = 15, file: StaticString = #filePath, line: UInt = #line) {
    let it = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", text)).firstMatch
    XCTAssertTrue(it.waitForExistence(timeout: seconds), "no text \(text)", file: file, line: line)
  }

  /// A button by what VoiceOver says of it.
  private func labelled(_ label: String) -> XCUIElement {
    app.buttons.matching(NSPredicate(format: "label == %@", label)).firstMatch
  }

  private func back() {
    app.navigationBars.buttons.element(boundBy: 0).tap()
  }

  /// A new reader: the guide, the story that comes with the app and its player, and the other pages.
  func testTheScreensOfANewReader() {
    app.launchArguments = ["-fresh"]
    app.launch()
    see("به کتاب گویا خوش آمدید")
    shot("01-guide")
    tap("understood")

    see("کتابتان را بشنوید")
    see("نامه‌ی ناخدا")
    shot("02-first-page")

    tap("book-sample")
    tap("play")
    XCTAssertTrue(labelled("مکث").waitForExistence(timeout: 15), "the story does not play")
    sleep(4)
    shot("03-player")
    tap("text")
    see("باران از سر شب می‌بارید و کوچه‌های بندر خالی بود.")
    shot("04-text")
    tap("close")
    tap("play")  // pause
    XCTAssertTrue(labelled("پخش").waitForExistence(timeout: 15), "the story does not pause")

    tap("chapters")
    see("فصل چهارم")
    shot("05-chapters")
    app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1)).tap()  // beside the sheet: it goes away
    tap("speed")
    see("سرعت خواندن")
    shot("06-speed")
    tap("۱٫۲۵ برابر")
    tap("sleep")
    see("آخر فصل")
    shot("07-sleep")
    tap("۱۵ دقیقه")
    tap("options")
    see("ساختن دوباره")
    shot("08-options")
    tap("تغییر نام")
    XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 15))
    shot("09-rename")
    app.alerts.buttons["نه"].tap()
    back()

    tap("تنظیمات")
    see("درباره‌ی برنامه")
    shot("10-settings")
    tap("story")
    see("من چطور کتاب می‌خوانم؟")
    shot("11-story")
    back()
    tap("corrections")
    let word = app.textFields["word"]
    XCTAssertTrue(word.waitForExistence(timeout: 15))
    word.tap()
    word.typeText("Jane")
    let say = app.textFields["say"]
    say.tap()
    say.typeText("jeyn")
    tap("افزودن")
    see("jeyn")
    shot("12-corrections")
    back()
    back()

    tap("راهنما")
    see("به کتاب گویا خوش آمدید")
    tap("understood")

    // the only page that goes online; whatever it shows, with or without the internet, is kept
    tap("samples")
    see("کتاب‌های نمونه")
    let asking = app.activityIndicators.firstMatch
    let patience = Date().addingTimeInterval(45)
    while asking.exists && Date() < patience { sleep(1) }
    sleep(1)
    shot("13-samples")
  }

  /// A reader's own file becomes a book that can be heard: the voice runs in the app itself.
  func testABookIsMadeAndPlayed() throws {
    let file = FileManager.default.temporaryDirectory.appendingPathComponent("سفر به بندر.txt")
    let paragraph = "باران از سر شب می‌بارید و کوچه‌های بندر خالی بود. مریم پنجره را بست و کنار چراغ نشست. نامه هنوز روی میز بود.\n"
    // the first chapter is long enough to stand alone, so the app shows a book that can be heard while its rest is made
    try Data(("فصل اول\n" + String(repeating: paragraph, count: 6) + "فصل دوم\nصبح که شد، باران بند آمده بود.").utf8).write(to: file)
    app.launchArguments = ["-fresh", "-noguide", "-add", file.path]
    app.launch()
    see("سفر به بندر")
    shot("20-making")
    XCTAssertTrue(app.buttons["play"].waitForExistence(timeout: 600), "the first chapter was not made")
    shot("21-made")
    tap("play")
    XCTAssertTrue(labelled("مکث").waitForExistence(timeout: 15), "the book does not play")
    tap("text")
    see("مریم پنجره را بست و کنار چراغ نشست.")
    shot("22-text-of-the-book")
    tap("close")
    tap("play")  // pause
    back()

    see("کتاب‌های من", 30)
    shot("23-books")
    app.staticTexts["سفر به بندر"].firstMatch.tap()  // the card of the book being heard
    XCTAssertTrue(app.buttons["play"].waitForExistence(timeout: 15), "the card does not open the book")
  }

  /// A PDF becomes a book too: the app reads the picture of its page, never text hidden in the file. One page of the
  /// sample book of tests/books, for the simulator reads a page in about a minute.
  func testAPdfPageIsReadAndPlayed() throws {
    var root = URL(fileURLWithPath: #filePath)
    for _ in 0..<3 { root.deleteLastPathComponent() }
    let page = try XCTUnwrap(CGPDFDocument(root.appendingPathComponent("tests/books/sample.pdf") as CFURL)?.page(at: 3))
    let file = FileManager.default.temporaryDirectory.appendingPathComponent("یک صفحه.pdf")
    var box = page.getBoxRect(.mediaBox)
    let pdf = try XCTUnwrap(CGContext(file as CFURL, mediaBox: &box, nil))
    pdf.beginPDFPage(nil)
    pdf.drawPDFPage(page)
    pdf.endPDFPage()
    pdf.closePDF()

    app.launchArguments = ["-fresh", "-noguide", "-add", file.path]
    app.launch()
    see("یک صفحه")
    shot("40-pdf-making")
    XCTAssertTrue(app.buttons["play"].waitForExistence(timeout: 900), "the page was not read and spoken")
    tap("play")
    XCTAssertTrue(labelled("مکث").waitForExistence(timeout: 15), "the book does not play")
    tap("text")
    let words = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "چراغ را خاموش نکنید")).firstMatch
    XCTAssertTrue(words.waitForExistence(timeout: 15), "the words of the page are not in the text")
    shot("41-pdf-text")
    tap("close")
    tap("play")  // pause
  }

  /// The colours of the night. ios/scripts/screens.sh runs this one alone, after it has made the simulator dark.
  func testTheDarkColours() {
    app.launchArguments = ["-fresh", "-noguide"]
    app.launch()
    see("نامه‌ی ناخدا")
    shot("30-dark-first-page")
    tap("book-sample")
    tap("play")
    XCTAssertTrue(labelled("مکث").waitForExistence(timeout: 15), "the story does not play")
    sleep(3)
    shot("31-dark-player")
    tap("text")
    see("باران از سر شب می‌بارید و کوچه‌های بندر خالی بود.")
    shot("32-dark-text")
    tap("close")
    tap("play")  // pause
    tap("speed")
    see("سرعت خواندن")
    shot("33-dark-speed")
    tap("۱٫۲۵ برابر")
    back()
    tap("تنظیمات")
    see("درباره‌ی برنامه")
    shot("34-dark-settings")
  }
}
