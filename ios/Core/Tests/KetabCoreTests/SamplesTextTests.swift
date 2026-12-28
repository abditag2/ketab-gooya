import XCTest
@testable import KetabCore

final class SamplesTextTests: XCTestCase {
  private func entry(_ id: String, _ name: String) -> String {
    "<div class=\"flip-entry\" id=\"entry-\(id)\" tabindex=\"0\"><a href=\"https://drive.google.com/file/d/\(id)/view\"><img alt=\"PDF\"/><div class=\"flip-entry-title\">\(name)</div></a></div>"
  }

  func testTheBooksOfAFolder() throws {
    let page = "<div class=\"flip-entries\">" + entry("a-1_B", "نامه‌ی_ناخدا.pdf") + entry("b2", "Q&amp;A &#39;x&#39;.EPUB") + entry("c3", "a folder") + entry("d4", "photo.jpg") + "</div>"
    XCTAssertEqual([Sample(id: "a-1_B", title: "نامه‌ی ناخدا", file: "نامه‌ی_ناخدا.pdf"), Sample(id: "b2", title: "Q&A 'x'", file: "Q&A 'x'.EPUB")], try Samples.parse(page))
    XCTAssertEqual([], try Samples.parse("<div class=\"flip-entries\"></div>"))
  }

  func testAnotherPageIsNotAnEmptyFolder() {
    XCTAssertThrowsError(try Samples.parse("<html>Sign in</html>"))
  }
}
