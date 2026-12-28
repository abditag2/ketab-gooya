// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/book_rules.py (Apache-2.0, https://github.com/iw4p/ketab-ocr);
// `SequenceMatcher` follows CPython's difflib (PSF licence). Modified: ported from Python to Kotlin, and ported from
// Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// Book-level role fixes: what one page can't tell but the whole book can (a header repeated on many pages, the book's
/// footnote style, a verse book's section titles, a scanner's stamp, numbered sections).
enum BookRules {
  private static let PERSIAN_LETTER = "[ء-يپچژکگی]"
  private static let PERSIAN = Rx(PERSIAN_LETTER)
  // [\W_ـ=\-–—]: Python's \W inside a class, spelled out as "not a letter or digit"
  private static let NUMBER_LINE = Rx("^(?:\(Py.NW)|[_ـ=\\-–—])*[0-9۰-۹٠-٩]{1,4}(?:\(Py.NW)|[_ـ=\\-–—])*$")
  private static let SECTION_NUMBER = Rx("^(?:\(Py.NW)|[_ـ\\-–—])*([0-9۰-۹٠-٩]{1,3})(?:\(Py.NW)|[_ـ\\-–—])*$")
  private static let ENGLISH_NOTE = Rx("^[A-Za-z\"'”“(].*[-–—]\\s*[0-9۰-۹٠-٩.]{1,4}\\s*$|^\\s*[0-9۰-۹٠-٩]{1,4}\\s*[-–—]\\s*[A-Za-z]")
  // who made this copy: scanner, publisher, translator, editor... and web addresses. Never a heading.
  private static let CREDIT = Rx(
    "^\(Py.NW)*(scanned\\s+by|اسکن|ناشر|انتشارات|نشر\\s|ترجمه|ترجمهٔ|مترجم|گردآوری|تألیف|تالیف|نوشته|نوشتهٔ|ویراستار|ویرایش|" +
      "به\\s*کوشش|حروفچینی|صفحه\\s*آرایی|طراح|لیتوگرافی|شابک|تیراژ|چاپ\\s*(اول|دوم|سوم|:))",
    ignoreCase: true)
  private static let DIGIT = Rx("[0-9۰-۹٠-٩]")
  private static let WEB = Rx("www\\.|https?://|\\.(com|ir|org|net)\\b|@\(Py.W)", ignoreCase: true)
  private static let LATIN = Rx("[A-Za-z]")
  private static let NOT_KEY = Rx("[0-9۰-۹٠-٩\\s]|\(Py.NW)")
  // letters that differ only by their dots look alike to the reader: the same running header misread on different
  // pages keeps its dotless skeleton
  private static let SKELETON: [Char: Char] = {
    var map: [Char: Char] = [:]
    let groups: [(String, Char)] = [
      ("بپتثنیيئى", "ٮ"), ("جچحخ", "ح"), ("دذ", "د"), ("رزژ", "ر"), ("سش", "س"), ("صض", "ص"), ("طظ", "ط"), ("عغ", "ع"),
      ("فق", "ف"), ("کكگ", "ک"), ("آأإ", "ا"),
    ]
    for (from, to) in groups {
      for c in from.unicodeScalars { map[c] = to }
    }
    return map
  }()

  private static func skeleton(_ s: String) -> String { s.mapChars { SKELETON[$0] ?? $0 } }

  /// Text without digits, spaces and punctuation: the same running header on two pages gives the same key.
  static func lettersKey(_ text: String) -> String { NOT_KEY.replace(text, "") }

  static func fixBook(_ pages: [Page]) {
    fixRoles(pages)
    markCredits(pages)
    markRunningHeaders(pages)
    markSectionNumbers(pages)
    for p in pages { p.pairs = p.pairs.filter { p.lines[$0.0].role == .POETRY && p.lines[$0.1].role == .POETRY } }
  }

  private static func entryLines(_ p: Page) -> Set<Int> { Set(p.entries.flatMap { [$0.0, $0.1] }) }

  private static func counts(_ keys: [String]) -> [String: Int] {
    var out: [String: Int] = [:]
    for k in keys { out[k, default: 0] += 1 }
    return out
  }

  /// Page numbers at the page edge, 'English term - number' footnotes, poetry with Latin or digits is not verse, and
  /// a verse book's short lines between couplets are section titles (or running headers).
  static func fixRoles(_ pages: [Page]) {
    let lines = pages.flatMap { $0.lines }
    let verseBook = Double(lines.countIf { $0.role == .POETRY }) >= 0.5 * Double(max(1, lines.count))
    let topKeys = counts(pages.flatMap { p in
      Array(Set(p.lines.filter { Double($0.box[1]) / Double(p.height) < 0.16 }.map { lettersKey($0.text) }))
    })
    let englishNotes = lines.countIf { $0.role == .FOOTNOTE && ENGLISH_NOTE.containsMatchIn($0.text) } >= 3
    let numbered: Set<Role> = [.FOOTNOTE, .BODY, .OTHER, .CAPTION, .HEADING]
    let noted: Set<Role> = [.BODY, .POETRY, .OTHER]
    for p in pages {
      let inEntry = entryLines(p)
      for (i, line) in p.lines.enumerated() {
        if inEntry.contains(i) { continue }
        let t = line.text.trim()
        let y0 = Double(line.box[1]) / Double(p.height)
        let y1 = Double(line.box[3]) / Double(p.height)
        if numbered.contains(line.role) && NUMBER_LINE.matches(t) && (y1 > 0.88 || y0 < 0.08) {
          line.role = .PAGE_NUMBER
        } else if englishNotes && noted.contains(line.role) && y0 > 0.6 && ENGLISH_NOTE.containsMatchIn(t) {
          line.role = .FOOTNOTE
        } else if line.role == .POETRY && (LATIN.containsMatchIn(t) || digitShare(t) >= 0.3) {
          line.role = .BODY
        }
      }
      if verseBook {
        for (i, line) in p.lines.enumerated() {
          let t = line.text.trim()
          let narrow = Double(line.box[2] - line.box[0]) / Double(p.width) < 0.45
          if line.role == .BODY && !inEntry.contains(i) && PERSIAN.findAll(t).count >= 3 && !t.has("*") && narrow && t.length < 60 {
            line.role = (topKeys[lettersKey(t)] ?? 0) >= 3 && Double(line.box[1]) / Double(p.height) < 0.16 ? .HEADER : .HEADING
          }
        }
      }
    }
  }

  static func isCredit(_ text: String) -> Bool {
    let t = text.trim()
    return t.length < 60 && (CREDIT.find(t)?.range.lowerBound == 0 || WEB.containsMatchIn(t))
  }

  /// Credit lines are never headings; one that repeats on several pages is a stamp or watermark and is dropped.
  static func markCredits(_ pages: [Page]) {
    let repeats = counts(pages.flatMap { p in Array(Set(p.lines.filter { isCredit($0.text) }.map { lettersKey($0.text) })) })
    for p in pages {
      for line in p.lines {
        if !isCredit(line.text) || line.role == .HEADER || line.role == .PAGE_NUMBER || line.role == .OTHER { continue }
        if (repeats[lettersKey(line.text)] ?? 0) >= 2 {
          line.role = .OTHER
          for other in p.lines where (other.role == .HEADING || other.role == .FIGURE_TEXT) && touches(other, line) {
            other.role = .OTHER
          }
        } else if line.role == .HEADING {
          line.role = .BODY
          line.start = true
        }
      }
    }
  }

  /// Lines that read alike once dots are ignored.
  private final class Cluster {
    let skeleton: String
    var lines: [Line] = []
    var pages: [Int] = []

    init(_ skeleton: String) {
      self.skeleton = skeleton
    }

    func matches(_ key: String) -> Bool {
      let m = SequenceMatcher(key, skeleton)
      return m.realQuickRatio() >= 0.75 && m.ratio() >= 0.75
    }
  }

  /// Short lines at the top or bottom of the page that repeat (give or take misread dots) on >= minPages pages are
  /// running headers or footers.
  static func markRunningHeaders(_ pages: [Page], _ minPages: Int = 3) {
    var clusters: [Cluster] = []
    var away: [String] = []  // short lines inside the page
    for (k, p) in pages.enumerated() {
      let (top, bottom, h) = edgeRows(p)
      let inEntry = entryLines(p)
      for (i, line) in p.lines.enumerated() {
        let key = skeleton(lettersKey(line.text))
        if key.length < 2 || line.text.length > 60 || Double(line.box[2] - line.box[0]) > 0.6 * Double(p.width) || inEntry.contains(i) { continue }
        let id = ObjectIdentifier(line)
        // running heads are set small: a chapter title opening the page is taller than the text
        if (!top.contains(id) && !bottom.contains(id)) || Double(line.box[3] - line.box[1]) > 1.4 * h {
          away.append(key)
        } else if line.role != .POETRY {
          var cluster = clusters.first { $0.matches(key) }
          if cluster == nil {
            cluster = Cluster(key)
            clusters.append(cluster!)
          }
          cluster!.lines.append(line)
          cluster!.pages.append(k)
        }
      }
    }
    let marked: Set<Role> = [.BODY, .HEADING, .OTHER, .CAPTION]
    for c in clusters {
      if Set(c.pages).count < minPages { continue }
      if c.lines.contains(where: { $0.role == .HEADER }) || 3 * away.countIf({ c.matches($0) }) < c.lines.count {
        for (n, x) in c.lines.enumerated() {
          // the chapter title on the chapter's first page comes before the headers that repeat it
          let opensChapter = n == 0 && x.role == .HEADING && c.pages[1] > c.pages[0] && !DIGIT.containsMatchIn(x.text)
          if marked.contains(x.role) && !opensChapter { x.role = .HEADER }
        }
      }
    }
  }

  /// Sections that open with a bare number on its own line are headings, once the numbers go up through the book.
  static func markSectionNumbers(_ pages: [Page]) {
    var found: [(Int, Line)] = []
    for p in pages {
      let inEntry = entryLines(p)
      let (_, bottom, _) = edgeRows(p)
      let heights = p.lines.filter { $0.role == .BODY }.map { Double($0.box[3] - $0.box[1]) }.sorted()
      let h = heights.isEmpty ? 1.0 : heights[heights.count / 2]
      for (i, line) in p.lines.enumerated() {
        guard let m = SECTION_NUMBER.matchEntire(line.text) else { continue }
        if !inEntry.contains(i) && !bottom.contains(ObjectIdentifier(line)) && (line.role == .BODY || line.role == .HEADING) &&
          Double(line.box[2] - line.box[0]) < 3 * h && setApart(p, line, h) {
          found.append((Int(Rules.toAscii(m.groups[1])) ?? 0, line))
        }
      }
    }
    let rising = zip(found, found.dropFirst()).countIf { $0.1.0 > $0.0.0 }
    if found.count < 2 || Double(rising) < 0.5 * Double(found.count - 1) { return }
    for (_, line) in found {
      line.role = .HEADING
      line.start = true
    }
  }

  /// The lines with no text above them, and those with no text below them, in their own column; and the typical
  /// line height. Compared by identity.
  private static func edgeRows(_ p: Page) -> (Set<ObjectIdentifier>, Set<ObjectIdentifier>, Double) {
    if p.lines.isEmpty { return ([], [], 1.0) }
    let heights = p.lines.map { Double($0.box[3] - $0.box[1]) }.sorted()
    let h = heights[heights.count / 2]
    func over(_ a: Line, _ b: Line) -> Bool {  // b is above a, in the same column
      let overlap = min(a.box[2], b.box[2]) - max(a.box[0], b.box[0])
      return overlap > 0 && Double(b.box[3]) <= Double(a.box[1]) + 0.3 * h
    }
    let first = p.lines.filter { a in !p.lines.contains { b in b !== a && over(a, b) } }
    let last = p.lines.filter { b in !p.lines.contains { a in a !== b && over(a, b) } }
    return (Set(first.map { ObjectIdentifier($0) }), Set(last.map { ObjectIdentifier($0) }), h)
  }

  /// No running text right above or below the line (within half a line height); a heading next to it is fine.
  private static func setApart(_ p: Page, _ line: Line, _ h: Double) -> Bool {
    for other in p.lines {
      if other === line || !(other.role == .BODY || other.role == .POETRY || other.role == .FOOTNOTE) { continue }
      let overlap = Double(min(line.box[2], other.box[2]) - max(line.box[0], other.box[0]))
      let gap = Double(max(other.box[1] - line.box[3], line.box[1] - other.box[3]))
      if overlap > -2 * h && gap < 0.5 * h { return false }
    }
    return true
  }

  private static func touches(_ a: Line, _ b: Line) -> Bool {
    let h = max(a.box[3] - a.box[1], b.box[3] - b.box[1])
    let overlap = min(a.box[2], b.box[2]) - max(a.box[0], b.box[0])
    let gap = max(a.box[1] - b.box[3], b.box[1] - a.box[3])
    return overlap > 0 && Double(gap) < 0.5 * Double(h)
  }

  private static func digitShare(_ text: String) -> Double {
    Double(DIGIT.findAll(text).count) / Double(max(1, text.replace(" ", "").length))
  }
}

/// CPython's difflib.SequenceMatcher (no junk; autojunk only matters for 200+ characters, and keys here are short).
struct SequenceMatcher {
  private let a: [UInt16]
  private let b: [UInt16]
  private let b2j: [UInt16: [Int]]

  init(_ a: String, _ b: String) {
    self.a = Array(a.utf16)
    self.b = Array(b.utf16)
    var places: [UInt16: [Int]] = [:]
    for (j, c) in self.b.enumerated() { places[c, default: []].append(j) }
    b2j = places
  }

  func realQuickRatio() -> Double { ratio(min(a.count, b.count), a.count + b.count) }

  func ratio() -> Double {
    var matches = 0
    var queue = [[0, a.count, 0, b.count]]
    while let q = queue.popLast() {
      let (alo, ahi, blo, bhi) = (q[0], q[1], q[2], q[3])
      let (i, j, k) = longestMatch(alo, ahi, blo, bhi)
      if k > 0 {
        matches += k
        if alo < i && blo < j { queue.append([alo, i, blo, j]) }
        if i + k < ahi && j + k < bhi { queue.append([i + k, ahi, j + k, bhi]) }
      }
    }
    return ratio(matches, a.count + b.count)
  }

  private func ratio(_ matches: Int, _ length: Int) -> Double { length > 0 ? 2.0 * Double(matches) / Double(length) : 1.0 }

  private func longestMatch(_ alo: Int, _ ahi: Int, _ blo: Int, _ bhi: Int) -> (Int, Int, Int) {
    var besti = alo
    var bestj = blo
    var bestSize = 0
    var j2len: [Int: Int] = [:]
    for i in until(alo, ahi) {
      var next: [Int: Int] = [:]
      for j in b2j[a[i]] ?? [] {
        if j < blo { continue }
        if j >= bhi { break }
        let k = (j2len[j - 1] ?? 0) + 1
        next[j] = k
        if k > bestSize {
          besti = i - k + 1
          bestj = j - k + 1
          bestSize = k
        }
      }
      j2len = next
    }
    return (besti, bestj, bestSize)
  }
}
