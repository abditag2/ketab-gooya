import Foundation

/// Free-standing printed lines in the lower 85% of a page, such as the one above the footnotes: of any length, and
/// also faint or a little tilted, as in old scans. (Footnotes.separatorRules only knows short, level, black ones.)
/// Ported from Kotlin to Swift.
enum PrintedLines {
  private static let WIDTH = 620

  /// x0, x1 and y of each line, as shares of the page, from top to bottom.
  static func find(_ gray: Gray) -> [[Double]] {
    if gray.width == 0 || gray.height == 0 { return [] }
    let w = WIDTH
    let h = toInt((Double(WIDTH) * Double(gray.height) / Double(gray.width)).rounded(.toNearestOrAwayFromZero))
    if h == 0 { return [] }
    let g = Img.resizeArea(gray, w, h)
    let paper = Img.blur(g, 41)
    var ink = [UInt8](repeating: 0, count: w * h)  // 1 where the page is clearly darker than the paper around
    for i in ink.indices where Int(paper.data[i]) - Int(g.data[i]) > 22 { ink[i] = 1 }
    var run = Img.dilate(ink, w, h, 1, 3)
    run = Img.dilate(Img.erode(run, w, h, 31, 1), w, h, 31, 1)  // open: only what is 31 across stays
    run = Img.erode(Img.dilate(run, w, h, 9, 3), w, h, 9, 3)  // close
    let found = Img.components(run.map { $0 != 0 }, w, h)
    func share(_ y0: Int, _ y1: Int, _ x: Int, _ wide: Int) -> Double {
      let a = max(0, y0)
      let b = min(h, y1)
      if b <= a { return 1.0 }
      var sum = 0
      for y in a..<b {
        for xx in x..<(x + wide) { sum += Int(ink[y * w + xx]) }
      }
      return Double(sum) / Double((b - a) * wide)
    }
    var out: [[Double]] = []
    for box in Img.boxes(found.labels, found.count, w, h) {
      let x = box[0], y = box[1], wide = box[2], t = box[3]
      let thick: Double = 4 + 0.03 * Double(wide)
      if wide < 50 || Double(t) > thick { continue }
      if Double(y) < 0.15 * Double(h) || Double(y + t) > 0.96 * Double(h) { continue }
      if share(y - 5, y - 1, x, wide) >= 0.12 { continue }
      if share(y + t + 1, y + t + 5, x, wide) >= 0.12 { continue }
      out.append([Double(x) / Double(WIDTH), Double(x + wide) / Double(WIDTH), (Double(y) + Double(t) / 2.0) / Double(h)])
    }
    return out.sortedBy { $0[2] }
  }
}
