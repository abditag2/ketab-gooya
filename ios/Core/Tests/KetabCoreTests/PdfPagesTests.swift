import CoreGraphics
import XCTest
@testable import KetabCore

/// PDF files made here, to see that a page comes out the right way up and that a file that cannot be read is refused.
final class PdfPagesTests: XCTestCase {
  private let file = Repo.temp("page.pdf")

  override func tearDown() {
    try? FileManager.default.removeItem(at: file)
  }

  /// A page of 300 x 400 points with a black bar near its top left corner; locked when a password is given.
  static func write(_ file: URL, password: String? = nil) throws {
    var box = CGRect(x: 0, y: 0, width: 300, height: 400)
    var info: [CFString: Any] = [:]
    if let password {
      info[kCGPDFContextUserPassword] = password
      info[kCGPDFContextOwnerPassword] = password
    }
    let context = try XCTUnwrap(CGContext(file as CFURL, mediaBox: &box, info as CFDictionary))
    context.beginPDFPage(nil)
    context.setFillColor(red: 0, green: 0, blue: 0, alpha: 1)
    context.fill(CGRect(x: 30, y: 320, width: 120, height: 40))  // from the bottom left corner, as PDF counts
    context.endPDFPage()
    context.closePDF()
  }

  func testAPageComesOutTheRightWayUp() throws {
    try PdfPagesTests.write(file)
    let pages = try PdfPages(file)
    XCTAssertEqual(1, pages.count)
    let (gray, scale) = try pages.render(0)
    XCTAssertEqual(200.0 / 72, scale, accuracy: 1e-9)
    XCTAssertEqual([834, 1112], [gray.width, gray.height])  // 300 x 400 points at 200 dots an inch, rounded up
    func at(_ x: Double, _ y: Double) -> Int { gray[Int(x * scale), Int(y * scale)] }  // points from the top left
    XCTAssertLessThan(at(90, 60), 30)  // the bar: 30 to 150 points from the left, 40 to 80 from the top
    XCTAssertGreaterThan(at(210, 60), 225)  // where it would be if left and right were swapped
    XCTAssertGreaterThan(at(90, 340), 225)  // or top and bottom
    XCTAssertGreaterThan(at(90, 20), 225)
    XCTAssertGreaterThan(at(90, 100), 225)
    XCTAssertGreaterThan(at(170, 60), 225)
  }

  func testALockedPdfIsRefusedInPersian() throws {
    try PdfPagesTests.write(file, password: "secret")
    XCTAssertThrowsError(try PdfPages(file)) { XCTAssertEqual("این PDF رمز دارد. اول رمزش را بردارید.", ($0 as? Failure)?.message) }
  }

  func testAFileThatIsNoPdfIsRefusedInPersian() throws {
    try Data("%PDF-1.4\nnothing more".utf8).write(to: file)
    XCTAssertThrowsError(try PdfPages(file)) { XCTAssertEqual("این فایل خراب است یا خوانده نمی‌شود.", ($0 as? Failure)?.message) }
  }
}
