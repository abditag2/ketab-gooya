// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/lines/boxes.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// Line boxes on pages of couplets: halves cut apart, half-lines in pieces joined, specks between the halves dropped.
enum Boxes {
  private static let WIDE_HALF = 4.0  // a couplet half is at least this many line heights wide
  private static let HALF_GAP = 0.5  // and the blank between the halves at least this many line heights
  private static let GUTTER_ROWS = 4  // rows of couplets that make a gutter
  private static let GUTTER_CROSS = 0.1  // share of the lines that may cross the gutter
  private static let COUPLET_SHARE = 0.5  // share of the lines that are couplet halves
  private static let JOIN_GAP = 2.5  // pieces of a half-line at most this many line heights apart are joined

  /// Two wide boxes side by side on one row (the halves of a couplet) that overlap a little are cut apart at the
  /// blank gap between them: the line finder sometimes stretches one half into the other, and the reader then reads
  /// the other half's last letters too.
  static func partOverlaps(_ boxes: [Box], _ gray: Gray) -> [Box] {
    if boxes.count < 2 { return boxes }
    let t = Int(Img.otsu(gray.data))
    let width = gray.width
    var out = boxes
    for i in out.indices {
      for j in until(i + 1, out.count) {
        let iLeft = out[i][0] <= out[j][0]
        let left = iLeft ? out[i] : out[j]
        let right = iLeft ? out[j] : out[i]
        let hl = left[3] - left[1]
        let hr = right[3] - right[1]
        let h = min(hl, hr)
        if h <= 0 || h < 0.75 * max(hl, hr) || min(left[2] - left[0], right[2] - right[0]) < WIDE_HALF * h { continue }
        var y0 = toInt(max(left[1], right[1]))
        var y1 = toInt(min(left[3], right[3]))
        if Double(y1 - y0) < 0.5 * h || left[2] <= right[0] || left[2] - right[0] > h { continue }
        var x0 = toInt(max(left[0], right[0] - 3 * h))
        var x1 = toInt(min(right[2], left[2] + 3 * h))
        // as numpy slices
        x0 = max(0, x0)
        x1 = min(width, x1)
        y0 = max(0, y0)
        y1 = min(gray.height, y1)
        let cols = until(x0, x1).map { x -> Bool in
          for y in until(y0, y1) where gray[x, y] <= t { return true }
          return false
        }
        guard let gap = widestBlank(cols) else { continue }
        if Double(gap.1 - gap.0) < HALF_GAP * h { continue }
        let g0 = x0 + gap.0
        let g1 = x0 + gap.1
        if Double(g0) > right[0] || Double(g1) < left[2] - h { continue }
        let newRight = min(left[2], max(Double(g0 + 1), right[0]))  // where the left box now ends
        let newLeft = max(right[0], min(Double(g1 - 1), newRight))  // where the right box now starts
        out[iLeft ? i : j][2] = newRight
        out[iLeft ? j : i][0] = newLeft
      }
    }
    return out
  }

  /// On a page of couplets (a gutter with rows that rhyme across it), the pieces of one half-line are joined into one
  /// box, and specks inside the gutter are dropped. Pages without a gutter or rhyme stay as found (nil).
  static func verseRows(_ boxes: [Box], _ texts: [String]) -> [Box]? {
    guard let gutter = gutter(boxes) else { return nil }
    if Rules.isVerse(gutter.rows, texts) != true { return nil }
    let g0 = gutter.x0
    let g1 = gutter.x1
    let h = lineHeight(boxes)
    func inGutter(_ b: Box) -> Bool {
      let c = (b[0] + b[2]) / 2
      return g0 <= c && c <= g1 && b[2] - b[0] < 1.5 * h
    }
    func side(_ b: Box) -> Int { b[0] >= g0 ? 1 : (b[2] <= g1 ? -1 : 0) }  // right, left, neither
    var out: [Box] = []
    for b in boxes.filter({ !inGutter($0) }).sortedBy({ -$0[2] }) {
      let at = out.firstIndex { o in
        let sameRow = min(o[3], b[3]) - max(o[1], b[1]) >= 0.5 * min(o[3] - o[1], b[3] - b[1])
        let sameSide = side(b) != 0 && side(b) == side(o)
        let near = o[0] - b[2] <= JOIN_GAP * h
        let ratio = (b[3] - b[1]) / max(1.0, o[3] - o[1])
        return sameRow && sameSide && near && 0.6 <= ratio && ratio <= 1.6
      }
      if let k = at {
        out[k][0] = min(out[k][0], b[0])
        out[k][1] = min(out[k][1], b[1])
        out[k][3] = max(out[k][3], b[3])
      } else {
        out.append(b)
      }
    }
    if out.count == boxes.count { return nil }
    return out.sortedBy { -$0[2] }.sortedBy { $0[1] }
  }

  /// (x0, x1, rows) of the blank band between the halves of couplets: at least GUTTER_ROWS rows with a wide box
  /// ending right of it and another starting left of it (rows: their (right, left) ids), couplets making up
  /// COUPLET_SHARE of the lines, and hardly any box crossing the band. Nil when the page has no such band.
  private static func gutter(_ boxes: [Box]) -> (x0: Double, x1: Double, rows: [(Int, Int)])? {
    let h = lineHeight(boxes)
    func isLine(_ b: Box) -> Bool { 0.6 * h <= b[3] - b[1] && b[3] - b[1] <= 1.8 * h && b[2] - b[0] >= h }
    let lines = boxes.filter(isLine)
    if lines.count < 2 * GUTTER_ROWS { return nil }
    let lo = lines.map { $0[0] }.min() ?? 0
    let hi = lines.map { $0[2] }.max() ?? 0
    let span = hi - lo
    let start = toInt(lo + 0.3 * span)
    let end = toInt(lo + 0.7 * span)
    if end <= start { return nil }
    let notBlank = (start..<end).map { x -> Bool in
      Double(lines.countIf { $0[0] <= Double(x) && Double(x) <= $0[2] }) > GUTTER_CROSS * Double(lines.count)
    }
    guard let run = widestBlank(notBlank) else { return nil }
    if Double(run.1 - run.0) < 0.3 * h { return nil }
    let g0 = Double(start + run.0)
    let g1 = Double(start + run.1 - 1)
    var pairs: [(Int, Int)] = []
    for (i, b) in boxes.enumerated() {
      if !isLine(b) || b[0] < g1 { continue }
      let left = boxes.indices.filter { k -> Bool in
        let c = boxes[k]
        return isLine(c) && c[2] <= g0 && min(b[3], c[3]) - max(b[1], c[1]) >= 0.5 * min(b[3] - b[1], c[3] - c[1])
      }
      guard var best = left.first else { continue }
      for k in left where boxes[k][2] > boxes[best][2] { best = k }  // the first of the widest, as Python's max
      if min(b[2] - b[0], boxes[best][2] - boxes[best][0]) >= WIDE_HALF * h { pairs.append((i, best)) }
    }
    if pairs.count < GUTTER_ROWS || Double(2 * pairs.count) < COUPLET_SHARE * Double(lines.count) { return nil }
    return (g0, g1, pairs)
  }

  /// (start, end) of the longest run of false in cols, nil when there is none.
  private static func widestBlank(_ cols: [Bool]) -> (Int, Int)? {
    var best: (Int, Int)?
    var start: Int?
    for k in 0...cols.count {
      let v = k == cols.count || cols[k]
      if !v && start == nil {
        start = k
      } else if v, let s = start {
        if best == nil || k - s > best!.1 - best!.0 { best = (s, k) }
        start = nil
      }
    }
    return best
  }
}
