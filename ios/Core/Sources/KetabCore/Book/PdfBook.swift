import Foundation

/// Reads a PDF by looking at its pages, scanned or not. Persian PDFs often carry a broken text layer (wrong letters,
/// reversed words, lost half-spaces), so the printed page is the only thing worth trusting.
final class PdfBook {
  private let pdf: URL
  private let job: BookJob
  private let cleaner: Cleaner

  /// `cleaner`: the file `cleaner.bin`, the numbers of the network that tells the text of a page from the rest.
  init(_ pdf: URL, _ workDir: URL, cleaner: URL) throws {
    self.pdf = pdf
    job = BookJob(workDir)
    self.cleaner = try Cleaner(cleaner)
  }

  /// Reads on until `draft` has a new chapter or the book ends. Pages read before are not read again.
  /// `onPage` gets the pages read and the total, and may return false to stop; then this returns false.
  func read(_ draft: Draft, _ models: () throws -> BookModels, _ onPage: (Int, Int) -> Bool) throws -> Bool {
    let document = try PdfPages(pdf)
    let total = document.count
    let before = draft.chapters.count
    var end = draft.nextPage
    while !draft.complete && draft.chapters.count == before {
      let done = end
      end = min(total, max(end + PdfBook.BATCH, PdfBook.FIRST))
      for i in until(done, end) {
        if !onPage(i, total) { return false }
        if !job.isDone(i) {
          try autoreleasepool { _ = try job.analyze(models(), document, i, pdf.path) }
        }
      }
      if !onPage(end, total) { return false }
      // The rules that find running headers and stamps compare pages with their neighbours, and a paragraph may go on
      // over the page: so the last pages wait for the next round.
      let sure = end == total ? total : end - PdfBook.AHEAD
      let from = max(0, draft.nextPage - PdfBook.BEHIND)
      let pages = try until(from, end).map { try job.load($0) }
      BookRules.fixBook(pages)
      cleaner.mark(pages)
      Paragraphs.mend(pages)
      let blocks = BookRenderer().render(pages)
      let parts = until(draft.nextPage, sure).map { blocks[$0 - from].compactMap { PdfBook.part($0) } }
      var start = 0
      if draft.nextPage == 0 {
        guard let s = FrontMatter.end(parts, all: sure == total) else { continue }
        start = s
      }
      try draft.add(Array(parts.dropFirst(start).joined()), nextPage: sure, last: end == total)
    }
    return true
  }

  private static let FIRST = 8  // pages before the first decision
  private static let BATCH = 4
  private static let AHEAD = 2
  private static let BEHIND = 30

  /// Notes, tables, pictures and code are for the eye: they are not read aloud.
  static func part(_ b: Block) -> Part? {
    switch b.kind {
    case .HEADING: return .title(b.text)
    case .PARAGRAPH: return TextFiles.isNumberedHeading(b.text) ? .title(b.text) : .paragraph(b.text)
    case .COUPLET: return .paragraph(b.parts.joined(separator: "، ") + ".")
    default: return nil
    }
  }

  /// The models that read a page, from the folder of the model files.
  static func models(_ dir: URL, _ threads: Int) throws -> BookModels {
    try BookModels(
      reader: KetabOcr(dir.appendingPathComponent("ocr_reader.onnx"), dir.appendingPathComponent("ocr_lines.onnx"), threads: threads),
      couplets: CoupletModel(dir.appendingPathComponent("ocr_couplets.onnx"), threads: threads),
      english: EnglishReader(dir.appendingPathComponent("ocr_english.onnx"), threads: threads))
  }
}
