import Foundation

/// Mends where paragraphs start. The page rules judge each page alone, so they cannot tell whether its first line goes
/// on from the page before; the end of that page can. They also miss headings that fill most of a line.
enum Paragraphs {
  /// To be called when headers and notes are marked.
  static func mend(_ pages: [Page]) {
    for p in pages {
      for l in p.lines where l.role == .BODY && l.text.isBlank { l.role = .HEADER }  // an ornament, which would end the paragraph around it
    }
    talk(pages)
    var before: Page?
    for p in pages {
      let body = text(p).filter { $0.role == .BODY }
      partHeadings(body)
      quotations(body)
      guard let first = text(p).first else { continue }  // a page of pictures does not end a sentence
      if let b = before, let last = text(b).last, first.role == .BODY && last.role == .BODY {
        let ended = ends(last.text)
        let short = gap(last, text(b) + text(p))  // both pages: a motto alone on its page is not a full line
        if !ended && short < 0.08 {
          first.start = false
        } else if (short >= 0.08 && (ended || text(b).count < 5)) || short > 0.4 {
          first.start = true  // a line that stops half way ends a paragraph, full stop or not, and so does a motto
        }
      }
      before = p
    }
  }

  /// Novels from the web give each speaker a sign: `_سلام`, `+سلام`, `*سلام`. Where that is the custom, such a line starts a paragraph.
  private static func talk(_ pages: [Page]) {
    let said = pages.flatMap { text($0) }.filter { $0.role == .BODY && SPEAKER.containsMatchIn($0.text) }
    var bySign: [Char: [Line]] = [:]
    for l in said {
      if let sign = l.text.trimStart().firstChar { bySign[sign, default: []].append(l) }
    }
    for l in bySign.values where l.count >= 3 { l.forEach { $0.start = true } }
  }

  private static let SPEAKER = Rx("^\\s*[_+*×]\\s?[\\u0621-\\u06CC«\"]")

  /// On a justified page, a line with extra space above that stops early, and not at a sentence's end, is a heading.
  private static func partHeadings(_ l: [Line]) {
    if l.count < 8 { return }
    let height = median(l.map { Double($0.box[3] - $0.box[1]) })
    let left = Double(leftEdge(l))
    let y = l.map { Double($0.box[1] + $0.box[3]) / 2.0 }
    let steps = zip(y, y.dropFirst()).map { $1 - $0 }.filter { $0 > height / 2 }
    if steps.isEmpty { return }
    let pitch = median(steps)
    if Double(l.countIf { abs(Double($0.box[0]) - left) < height / 2 }) < 0.6 * Double(l.count) { return }
    for i in 1..<(l.count - 1) {
      let last = l[i].text.lastChar
      if y[i] - y[i - 1] > 1.35 * pitch && Double(l[i].box[0]) - left > 1.2 * height && Double(l[i + 1].box[0]) - left < height
        && !ends(l[i].text) && last != nil && !last!.isIn("،؛") {
        l[i].start = true
        l[i + 1].start = true
      }
    }
  }

  private static let SAID = Rx("[.!؟?…]\\s?»\\s*$")  // someone finished talking

  /// In a quotation set in from both margins every line looks like the first of a paragraph. Only one after a short line is.
  private static func quotations(_ l: [Line]) {
    if l.count < 3 { return }
    let height = median(l.map { Double($0.box[3] - $0.box[1]) })
    let right = l.map { $0.box[2] }.max() ?? 0
    var from = 0
    while from < l.count {
      var to = from + 1
      while to < l.count && Double(abs(l[to].box[2] - l[from].box[2])) < 0.4 * height { to += 1 }
      let block = Array(l[from..<to])
      from = to
      if Double(right - block[0].box[2]) < 0.6 * height { continue }
      // two lines, at the foot of a page: the first goes on if it is full and its sentence is not over
      if block.count == 2 && Double(abs(block[0].box[0] - leftEdge(l))) < 0.6 * height && !ends(block[0].text) { block[1].start = false }
      if block.count < 3 { continue }
      let left = block.map { $0.box[0] }.min() ?? 0
      let full = block.map { Double($0.box[0] - left) < 0.6 * height }
      // paragraphs of one line, as in talk, stop anywhere; the lines of a quotation all go to its edge
      if Double(full.dropLast().countIf { $0 }) < 0.6 * Double(block.count - 1) { continue }
      for i in 1..<block.count { block[i].start = !full[i - 1] || SAID.containsMatchIn(block[i - 1].text) }
    }
  }

  private static func leftEdge(_ l: [Line]) -> Int { l.map { $0.box[0] }.sorted()[l.count / 5] }

  private static let SKIPPED: Set<Role> = [.HEADER, .PAGE_NUMBER, .FIGURE_TEXT, .OTHER, .TABLE, .FOOTNOTE, .CAPTION]

  private static func text(_ p: Page) -> [Line] {
    p.inOrder().filter { !SKIPPED.contains($0.role) && $0.text.any(\.isLetterOrDigit) }
  }

  static func ends(_ s: String) -> Bool {
    guard let last = s.trimEnd({ $0.isSpace || $0.isIn("»\"”)]' ") || $0.isDigit }).lastChar else { return true }
    return last.isIn(".!؟?…:")
  }

  /// How far from the left edge of the text the line stops, as a share of the text's width.
  private static func gap(_ l: Line, _ all: [Line]) -> Double {
    let body = all.filter { $0.role == .BODY }
    let left = leftEdge(body)
    let right = body.map { $0.box[2] }.max() ?? 0
    return Double(l.box[0] - left) / Double(max(1, right - left))
  }
}
