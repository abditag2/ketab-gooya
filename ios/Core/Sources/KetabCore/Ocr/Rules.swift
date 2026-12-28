// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/rules.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// Page layout rules on top of the found lines: split two-page spreads, give each line a role, order the lines, mark
/// paragraph starts and couplets. Right-to-left throughout: columns right to left, a spread's right page first, a
/// couplet's right half first. A layout detector's regions would arrive as per-line role hints; the app has none.
enum Rules {
  private static let HINTED: Set<Role> = [.HEADING, .HEADER, .FOOTNOTE, .CAPTION, .TABLE, .FIGURE_TEXT, .CODE]
  private static let FLOWING: Set<Role> = [.BODY, .HEADING, .POETRY, .CAPTION, .CODE]
  private static let DIGITS_ONLY = Rx("^[\\s\\-–—()\\[\\]۰-۹٠-٩0-9.:/]+$")
  private static let LEADER_NUMBER = Rx("^[\\s.…·ـ_\\-]*[0-9۰-۹٠-٩]{1,4}[\\s.…·ـ_\\-]*$")  // "۴۳......": a contents page number
  private static let LEADER = Rx("^[\\s.…·ـ_\\-]*$")
  static let PERSIAN_LETTER = Rx("[ء-يپچژکگیۀ]")
  private static let FOLD: [Char: Char] = ["ي": "ی", "ى": "ی", "ك": "ک", "ة": "ه", "ۀ": "ه", "أ": "ا", "إ": "ا", "آ": "ا"]
  private static let NOTE_NUMBER = Rx("^\(Py.NW){0,2}([0-9۰-۹٠-٩]{1,3})\\s*[.)\\-:]|^[^.:]{1,40}\\.\\s*([0-9۰-۹٠-٩]{1,3})\\s*:")

  final class Layout {
    var order: [Int] = []
    var roles: [Int: Role] = [:]
    var starts: Set<Int> = []
    var pairs: [(Int, Int)] = []  // couplets: (right half, left half)
    var entries: [(Int, Int)] = []  // contents rows: (title, page number)
    var spread = false
  }

  /// `hints`: per-line roles from a layout detector; `figures`: picture boxes, which narrow the lines beside them.
  static func layout(_ boxes: [Box], _ texts: [String], _ width: Double, _ height: Double, _ hints: [Int: Role], _ figures: [Box]) -> Layout {
    let out = Layout()
    if boxes.isEmpty { return out }
    let hm = lineHeight(boxes)
    let spread = splitSpread(boxes, width, height)
    out.spread = spread != nil
    var parts = [Array(boxes.indices)]
    if let s = spread { parts = [s.0, s.1] }
    for ids in parts {
      let part = page(ids, boxes, texts, hm, hints, figures)
      out.order += part.order
      for (i, role) in part.roles { out.roles[i] = role }
      out.starts.formUnion(part.starts)
      out.pairs += part.pairs
      out.entries += part.entries
    }
    return out
  }

  /// A landscape scan of two pages: the widest empty vertical band near the middle. (right page ids, left page ids).
  static func splitSpread(_ boxes: [Box], _ width: Double, _ height: Double) -> ([Int], [Int])? {
    if width < 1.1 * height || boxes.count < 6 { return nil }
    var cover = [Int](repeating: 0, count: toInt(width) + 1)
    let cy = boxes.map { ($0[1] + $0[3]) / 2 }
    let yLo = percentile(cy, 5.0)
    let yHi = percentile(cy, 95.0)
    for (b, c) in zip(boxes, cy) {
      // only body lines count: a line spanning both pages would be a merge error, margins say nothing of the gutter
      if b[2] - b[0] < 0.6 * width && yLo <= c && c <= yHi {
        for x in through(max(0, toInt(b[0])), min(toInt(b[2]), cover.count - 1)) { cover[x] += 1 }
      }
    }
    let allowed = max(1, toInt(0.04 * Double(boxes.count)))  // a speck or a stray mark may cross the gutter
    var bestRun = 0
    var gutter: Int?
    var run = 0
    for x in until(toInt(0.35 * width), toInt(0.65 * width)) {
      run = cover[x] <= allowed ? run + 1 : 0
      if run > bestRun {
        bestRun = run
        gutter = x - run / 2
      }
    }
    guard let g = gutter, Double(bestRun) >= 0.01 * width else { return nil }
    let right = boxes.indices.filter { (boxes[$0][0] + boxes[$0][2]) / 2 >= Double(g) }
    let left = boxes.indices.filter { (boxes[$0][0] + boxes[$0][2]) / 2 < Double(g) }
    return (right, left)
  }

  /// Do these side-by-side rows rhyme like Persian verse? nil when there is too little text to judge.
  static func isVerse(_ pairs: [(Int, Int)], _ texts: [String]) -> Bool? {
    var both: [(String, String)] = []
    for (a, b) in pairs {
      if let x = ending(texts[a], 1), let y = ending(texts[b], 1) { both.append((x, y)) }
    }
    if both.count < 3 { return nil }
    if Double(both.countIf { $0.0 == $0.1 }) >= 0.5 * Double(both.count) { return true }  // masnavi: each couplet rhymes in itself
    let ends = pairs.compactMap { ending(texts[$0.1], 2) }
    // ghazal: one rhyme throughout
    var counts: [String: Int] = [:]
    for e in ends { counts[e, default: 0] += 1 }
    return ends.count >= 4 && Double(counts.values.max() ?? 0) >= 0.6 * Double(ends.count)
  }

  /// Lines grouped into rows (centres within half a line height), top to bottom.
  static func rows(_ ids: [Int], _ boxes: [Box], _ hm: Double) -> [[Int]] {
    var out: [(cy: Double, ids: [Int])] = []
    for i in ids.sortedBy({ (boxes[$0][1] + boxes[$0][3]) / 2 }) {
      let cy = (boxes[i][1] + boxes[i][3]) / 2
      if let last = out.last, abs(cy - last.cy) < 0.5 * hm {
        out[out.count - 1].ids.append(i)
      } else {
        out.append((cy, [i]))
      }
    }
    return out.map { $0.ids }
  }

  /// Lines grouped into columns by horizontal overlap, right to left.
  static func columns(_ ids: [Int], _ boxes: [Box], _ hm: Double) -> [[Int]] {
    var groups: [(x1: Double, ids: [Int])] = []
    for i in ids.sortedBy({ boxes[$0][0] }) {
      if let last = groups.last, boxes[i][0] <= last.x1 - 0.4 * hm {
        groups[groups.count - 1].ids.append(i)
        groups[groups.count - 1].x1 = max(last.x1, boxes[i][2])
      } else {
        groups.append((boxes[i][2], [i]))
      }
    }
    return groups.sortedBy { -$0.x1 }.map { $0.ids }
  }

  static func fold(_ text: String) -> String { text.mapChars { FOLD[$0] ?? $0 } }

  private static func ending(_ text: String, _ n: Int) -> String? {
    let letters = PERSIAN_LETTER.findAll(fold(text)).map(\.value).joined()
    return letters.length >= n ? letters.drop(letters.length - n) : nil
  }

  /// Rows of exactly two boxes with a gap between them, the gaps lined up over >= 2 rows -> (right, left) pairs.
  private static func coupletRows(_ ids: [Int], _ boxes: [Box], _ hm: Double) -> [(Int, Int)] {
    var candidates: [(a: Int, b: Int, gap: Double)] = []
    for row in rows(ids, boxes, hm) where row.count == 2 {
      let r = row.sortedBy { -boxes[$0][2] }
      let (a, b) = (r[0], r[1])
      if boxes[a][0] - boxes[b][2] > 0.8 * hm { candidates.append((a, b, (boxes[a][0] + boxes[b][2]) / 2)) }
    }
    if candidates.count < 2 { return [] }
    let mid = median(candidates.map { $0.gap })
    let span = (candidates.map { boxes[$0.a][2] }.max() ?? 0) - (candidates.map { boxes[$0.b][0] }.min() ?? 0)
    return candidates.filter { abs($0.gap - mid) < 0.08 * span }.map { ($0.a, $0.b) }
  }

  /// Rows of a contents page: a title on the right, its page number on the left (>= 3 rows). [(title, number)]
  static func contentsRows(_ ids: [Int], _ boxes: [Box], _ texts: [String], _ hm: Double) -> [(Int, Int)] {
    var found: [(Int, Int)] = []
    for row in rows(ids, boxes, hm) {
      let r = row.sortedBy { -boxes[$0][2] }.filter { !LEADER.matches(texts[$0]) }
      if r.count == 2 {
        let (title, number) = (r[0], r[1])
        if LEADER_NUMBER.matches(texts[number]) && PERSIAN_LETTER.findAll(texts[title]).count >= 2 { found.append((title, number)) }
      }
    }
    return found.count >= 3 ? found : []
  }

  private static func page(_ ids: [Int], _ boxes: [Box], _ texts: [String], _ hm: Double, _ hints: [Int: Role], _ figures: [Box]) -> Layout {
    let out = Layout()
    if ids.isEmpty { return out }
    let top = ids.map { boxes[$0][1] }.min() ?? 0
    let bottom = ids.map { boxes[$0][3] }.max() ?? 0
    let span = max(1.0, bottom - top)
    let byY = ids.sortedBy { boxes[$0][1] }

    // contents rows: the title and its page number are one entry, read together
    out.entries = contentsRows(ids, boxes, texts, hm)
    for (title, number) in out.entries {
      out.roles[title] = .BODY
      out.roles[number] = .BODY
      out.starts.insert(title)
    }

    // page numbers: digits only, at the top or bottom edge of the text area
    for i in ids {
      if out.roles[i] != nil { continue }
      let t = texts[i].trim()
      let atEdge = boxes[i][1] - top < 0.06 * span || bottom - boxes[i][3] < 0.06 * span
      if atEdge && ((!t.isEmpty && DIGITS_ONLY.matches(t) && t.length <= 6) || (t.isEmpty && boxes[i][2] - boxes[i][0] < 2.5 * hm)) {
        out.roles[i] = .PAGE_NUMBER
      }
    }

    // the detector's roles win over the rules below
    for (k, i) in byY.enumerated() {
      guard let hint = hints[i], HINTED.contains(hint), out.roles[i] == nil else { continue }
      out.roles[i] = hint
      let prev: Int? = k > 0 ? byY[k - 1] : nil
      var opensBlock = true
      if let p = prev { opensBlock = out.roles[p] != hint || boxes[i][1] - boxes[p][3] > 0.8 * hm }
      // a program line stands on its own; a heading, note or caption starts where its block starts
      if hint == .CODE || ((hint == .HEADING || hint == .FOOTNOTE || hint == .CAPTION) && opensBlock) { out.starts.insert(i) }
    }
    var rest = byY.filter { out.roles[$0] == nil }

    // couplets: rows of two that rhyme
    var pairs = coupletRows(rest, boxes, hm)
    if isVerse(pairs, texts) == false { pairs = [] }
    for (a, b) in pairs {
      out.roles[a] = .POETRY
      out.roles[b] = .POETRY
      out.starts.insert(a)
    }
    out.pairs = pairs
    rest = rest.filter { out.roles[$0] == nil }

    for col in columns(rest, boxes, hm) { columnRoles(col, boxes, out, hm, figures) }

    out.order += order(ids, boxes, texts, out.roles, pairs + out.entries, hm)
    return out
  }

  /// Body and paragraph starts in one column.
  private static func columnRoles(_ col: [Int], _ boxes: [Box], _ out: Layout, _ hm: Double, _ figures: [Box]) {
    let x0 = percentile(col.map { boxes[$0][0] }, 10.0)
    let x1 = percentile(col.map { boxes[$0][2] }, 90.0)
    let width = max(1.0, x1 - x0)
    let (left, right) = textEdges(col, boxes, figures, x0, x1, hm)
    let ys = col.sortedBy { boxes[$0][1] }
    for i in col where out.roles[i] == nil { out.roles[i] = .BODY }
    // a paragraph starts after a short line, or with an indented first line (measured from the edges of the text
    // beside it: a picture in the column narrows the lines next to it, which are neither short nor indented)
    let body = ys.filter { out.roles[$0] == .BODY }
    for (p, i) in zip(body, body.dropFirst()) {
      let short = (right[i] ?? x1) - boxes[i][2]
      if (0.8 * hm < short && short < 0.5 * width) || boxes[p][0] - (left[p] ?? x0) > 2.0 * hm { out.starts.insert(i) }
    }
    if let first = body.first {
      let k = ys.firstIndex(of: first) ?? 0
      let short = (right[first] ?? x1) - boxes[first][2]
      if (k > 0 && out.roles[ys[k - 1]] == .HEADING) || (0.8 * hm < short && short < 0.5 * width) { out.starts.insert(first) }
    }
  }

  /// Left and right text edges of each line: the column's, or for lines beside a picture, the text's beside it.
  private static func textEdges(_ col: [Int], _ boxes: [Box], _ figures: [Box], _ x0: Double, _ x1: Double, _ hm: Double) -> ([Int: Double], [Int: Double]) {
    var left: [Int: Double] = [:]
    var right: [Int: Double] = [:]
    for i in col {
      left[i] = x0
      right[i] = x1
    }
    for f in figures {
      let beside = col.filter { boxes[$0][1] < f[3] && boxes[$0][3] > f[1] }
      let onLeft = beside.filter { f[2] <= boxes[$0][0] + 0.5 * hm }  // picture to the left of the line
      let onRight = beside.filter { f[0] >= boxes[$0][2] - 0.5 * hm }
      if onLeft.count >= 2 {
        let edge = percentile(onLeft.map { boxes[$0][0] }, 10.0)
        for i in onLeft { left[i] = max(left[i] ?? x0, edge) }
      }
      if onRight.count >= 2 {
        let edge = percentile(onRight.map { boxes[$0][2] }, 90.0)
        for i in onRight { right[i] = min(right[i] ?? x1, edge) }
      }
    }
    return (left, right)
  }

  /// Persian and Arabic digits as 0 to 9.
  static func toAscii(_ s: String) -> String {
    s.mapChars { c in
      switch c.value {
      case 0x06F0...0x06F9: return Char(c.value - 0x06F0 + 0x30) ?? c
      case 0x0660...0x0669: return Char(c.value - 0x0660 + 0x30) ?? c
      default: return c
      }
    }
  }

  /// Numbered notes follow their numbers; kept as they are unless every note is numbered.
  private static func byNoteNumber(_ notes: [Int], _ texts: [String]) -> [Int] {
    var groups: [(number: Int, ids: [Int])] = []
    for i in notes {
      if let m = NOTE_NUMBER.find(texts[i]), m.range.lowerBound == 0 {
        let number = m.groups[1].isEmpty ? m.groups[2] : m.groups[1]
        groups.append((Int(toAscii(number)) ?? 0, [i]))
      } else if !groups.isEmpty {
        groups[groups.count - 1].ids.append(i)
      } else {
        return notes
      }
    }
    if groups.count < 2 { return notes }
    return groups.sortedBy { $0.number }.flatMap { $0.ids }
  }

  private static let MIN_COLUMN_ROWS = 3  // rows of two lines that show where a gutter runs
  private static let COLUMN_ROWS = 6  // rows side by side that are two columns of running text, not couplets or labels
  private static let FULL_WIDTH = 0.7  // running text: the median line fills this share of its column's width

  private static func isLatin(_ c: Char) -> Bool { (0x41...0x5A).contains(c.value) || (0x61...0x7A).contains(c.value) }

  /// More Persian or Arabic letters than Latin ones: a line read right to left.
  static func rtl(_ text: String) -> Bool {
    text.countChars { (0x0600...0x06FF).contains($0.value) } > text.countChars(isLatin)
  }

  /// A column's lines in reading order. Rows of two lines show where a gutter runs; rows with a line across it (a
  /// spanning title, a masthead) cut the column into segments. A segment of COLUMN_ROWS or more rows with running text
  /// on both sides is two columns that `columns` joined because of the spanning lines: right column top to bottom, then
  /// the left one. Everything else (a couplet or two in prose, a label table, a label beside a formula) goes row by
  /// row, each row right to left unless it is code or Latin with no Persian line.
  private static func inRows(_ col: [Int], _ boxes: [Box], _ texts: [String], _ roles: [Int: Role], _ hm: Double) -> [Int] {
    let rs = rows(col, boxes, hm)
    func ltr(_ ids: [Int]) -> Bool {
      ids.contains { roles[$0] == .CODE } || (!ids.contains { rtl(texts[$0]) } && ids.contains { texts[$0].any(isLatin) })
    }
    func byRows(_ part: [[Int]]) -> [Int] {
      part.flatMap { row -> [Int] in
        let left = ltr(row)
        return row.sortedBy { left ? boxes[$0][0] : -boxes[$0][2] }
      }
    }
    var gaps: [Double] = []
    for row in rs where row.count == 2 {
      let r = row.sortedBy { -boxes[$0][2] }
      let (a, b) = (r[0], r[1])
      if boxes[b][2] < boxes[a][0] { gaps.append((boxes[b][2] + boxes[a][0]) / 2) }
    }
    if gaps.count < MIN_COLUMN_ROWS { return byRows(rs) }
    let x = median(gaps)
    // running text: most lines as wide as their column (labels are ragged)
    func full(_ side: [Int]) -> Bool {
      if side.isEmpty { return false }
      let w = side.map { boxes[$0][2] - boxes[$0][0] }.sorted()
      let widest = (side.map { boxes[$0][2] }.max() ?? 0) - (side.map { boxes[$0][0] }.min() ?? 0)
      return w[w.count / 2] >= FULL_WIDTH * widest
    }
    var out: [Int] = []
    var seg: [[Int]] = []
    func flush() {
      let both = seg.countIf { row in row.contains { boxes[$0][2] <= x } && row.contains { boxes[$0][0] >= x } }
      let ids = seg.flatMap { $0 }
      let right = ids.filter { boxes[$0][0] >= x }
      let left = ids.filter { boxes[$0][2] <= x }
      if both >= COLUMN_ROWS && ids.count < col.count && full(right) && full(left) {
        let (first, second) = ltr(ids) ? (left, right) : (right, left)
        out += inRows(first, boxes, texts, roles, hm) + inRows(second, boxes, texts, roles, hm)
      } else {
        out += byRows(seg)
      }
      seg = []
    }
    for row in rs {
      if row.contains(where: { boxes[$0][0] < x && x < boxes[$0][2] }) {
        flush()
        out += byRows([row])
      } else {
        seg.append(row)
      }
    }
    flush()
    return out
  }

  /// Header, columns right to left (a pair's second line right after the first), tables and figure text as blocks
  /// where they start, footnotes, page numbers last.
  private static func order(_ ids: [Int], _ boxes: [Box], _ texts: [String], _ roles: [Int: Role], _ pairs: [(Int, Int)], _ hm: Double) -> [Int] {
    var leftOf: [Int: Int] = [:]
    for (a, b) in pairs { leftOf[a] = b }
    let seconds = Set(leftOf.values)
    let main = ids.filter { i in roles[i].map { FLOWING.contains($0) } == true && !seconds.contains(i) }
    var flow: [Int] = []
    for col in columns(main, boxes, hm) {
      for i in inRows(col, boxes, texts, roles, hm) {
        flow.append(i)
        if let other = leftOf[i] { flow.append(other) }
      }
    }
    for kind in [Role.TABLE, Role.FIGURE_TEXT] {
      let block = ids.filter { roles[$0] == kind }
      if block.isEmpty { continue }
      let seq = rows(block, boxes, hm).flatMap { row in row.sortedBy { -boxes[$0][2] } }
      let y0 = block.map { boxes[$0][1] }.min() ?? 0
      let at = flow.firstIndex { boxes[$0][1] > y0 && roles[$0] != .CAPTION } ?? flow.count
      flow.insert(contentsOf: seq, at: at)
    }
    let header = ids.filter { roles[$0] == .HEADER }.sorted {
      boxes[$0][1] < boxes[$1][1] || (boxes[$0][1] == boxes[$1][1] && -boxes[$0][2] < -boxes[$1][2])
    }
    // notes set in two columns are read column by column, right column first
    let notes = byNoteNumber(columns(ids.filter { roles[$0] == .FOOTNOTE }, boxes, hm).flatMap { col in col.sortedBy { boxes[$0][1] } }, texts)
    let numbers = ids.filter { roles[$0] == .PAGE_NUMBER }
    return header + flow + notes + numbers
  }
}
