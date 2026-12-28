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

  /// Page `number` (from 1) of the sample book as a PDF of its own.
  static func writePage(_ number: Int, _ file: URL) throws {
    let sample = Repo.root.appendingPathComponent("tests/books/sample.pdf")
    let page = try XCTUnwrap(CGPDFDocument(sample as CFURL)?.page(at: number))
    var box = page.getBoxRect(.mediaBox)
    let context = try XCTUnwrap(CGContext(file as CFURL, mediaBox: &box, nil))
    context.beginPDFPage(nil)
    context.drawPDFPage(page)
    context.endPDFPage()
    context.closePDF()
  }

  /// The same page, but stored on its side: the file says to turn it a quarter to the right before it is shown.
  static func writeTurned(_ file: URL) throws {
    let bar = "0 g 30 320 120 40 re f"
    let objects = [
      "<< /Type /Catalog /Pages 2 0 R >>",
      "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
      "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Rotate 90 /Contents 4 0 R /Resources << >> >>",
      "<< /Length \(bar.utf8.count) >>\nstream\n" + bar + "\nendstream",
    ]
    var pdf = "%PDF-1.4\n"
    var places: [Int] = []
    for (i, object) in objects.enumerated() {
      places.append(pdf.utf8.count)
      pdf += "\(i + 1) 0 obj\n" + object + "\nendobj\n"
    }
    let table = pdf.utf8.count
    pdf += "xref\n0 \(objects.count + 1)\n0000000000 65535 f \n"
    for place in places { pdf += String(format: "%010ld 00000 n \n", place) }
    pdf += "trailer\n<< /Size \(objects.count + 1) /Root 1 0 R >>\nstartxref\n\(table)\n%%EOF\n"
    try Data(pdf.utf8).write(to: file)
  }

  func testAPageStoredOnItsSideIsTurned() throws {
    try PdfPagesTests.writeTurned(file)
    let (gray, scale) = try PdfPages(file).render(0)
    XCTAssertEqual([1112, 834], [gray.width, gray.height])  // 400 x 300 points once it is turned
    func at(_ x: Double, _ y: Double) -> Int { gray[Int(x * scale), Int(y * scale)] }  // points from the top left
    XCTAssertLessThan(at(340, 90), 30)  // the bar: now 320 to 360 points from the left, 30 to 150 from the top
    XCTAssertGreaterThan(at(60, 210), 225)  // where it would be if the page were turned to the left
    XCTAssertGreaterThan(at(60, 90), 225)
    XCTAssertGreaterThan(at(340, 210), 225)
    XCTAssertGreaterThan(at(300, 90), 225)
    XCTAssertGreaterThan(at(380, 90), 225)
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
