// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/convert.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin; pages are saved one by one so a conversion can stop and go on later.
// Modified for Ketab Gooya: writing DOCX, EPUB and searchable PDF files is left out. Ported from Kotlin to Swift,
// without the pictures of a page. See NOTICE in the repository root.
import Foundation

/// One book conversion in a folder: `pages/<name>.json` for every analysed page. A page already in `pages/` is not
/// analysed again, so a stopped conversion goes on where it stopped.
final class BookJob {
  let dir: URL
  private let stem: String
  private let pagesDir: URL

  init(_ dir: URL, _ stem: String = "book") {
    self.dir = dir
    self.stem = stem
    pagesDir = dir.appendingPathComponent("pages")
  }

  /// The page's name: `<stem>_p0003` for PDF page 3 (1-based).
  func name(_ index: Int) -> String {
    let number = String(index + 1)
    return stem + "_p" + String(repeating: "0", count: max(0, 4 - number.count)) + number
  }

  private func file(_ index: Int) -> URL { pagesDir.appendingPathComponent(name(index) + ".json") }

  func isDone(_ index: Int) -> Bool { FileManager.default.fileExists(atPath: file(index).path) }

  /// Renders PDF page `index` (0-based), analyses it and saves it.
  @discardableResult
  func analyze(_ models: BookModels, _ pages: PdfPages, _ index: Int, _ pdf: String) throws -> Page {
    let (gray, scale) = try pages.render(index)
    let page = try Analyze.analyzePage(models, name(index), gray, Source(pdf: pdf, index: index, scale: scale, hasText: false, scan: true))
    try save(index, page)
    return page
  }

  private func save(_ index: Int, _ page: Page) throws {
    try FileManager.default.createDirectory(at: pagesDir, withIntermediateDirectories: true)
    // written beside and then renamed: only a whole page counts as done
    try JSONSerialization.data(withJSONObject: page.toJson()).write(to: file(index), options: .atomic)
  }

  func load(_ index: Int) throws -> Page {
    guard let o = try JSONSerialization.jsonObject(with: Data(contentsOf: file(index))) as? [String: Any] else { throw Failure("a saved page is broken") }
    return try Page.fromJson(o)
  }
}
