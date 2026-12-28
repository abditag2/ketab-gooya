// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/ocr.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// A row-major boolean image: `true` = ink.
struct Mask {
  let height: Int
  let width: Int
  var data: [Bool]

  init(_ height: Int, _ width: Int, _ data: [Bool]) {
    self.height = height
    self.width = width
    self.data = data
  }

  subscript(y: Int, x: Int) -> Bool { data[y * width + x] }

  func rowCount(_ y: Int, _ x0: Int = 0, _ x1: Int? = nil) -> Int {
    var n = 0
    for x in until(max(0, x0), min(width, x1 ?? width)) where data[y * width + x] { n += 1 }
    return n
  }

  func columnAny(_ x: Int, _ y0: Int, _ y1: Int) -> Bool {
    for y in until(max(0, y0), min(height, y1)) where data[y * width + x] { return true }
    return false
  }

  func count() -> Int { data.countIf { $0 } }
}

/// A line box (x0, y0, x1, y1) in image pixels, as the line finder gives it.
struct LineBox {
  let x0: Double
  let y0: Double
  let x1: Double
  let y1: Double
}

/// numpy's default (linear) percentile of 8-bit values, from their histogram.
func percentile(_ hist: [Int], _ total: Int, _ q: Double) -> Double {
  let index = q / 100.0 * Double(total - 1)
  let lo = toInt(index.rounded(.down))
  let hi = toInt(index.rounded(.up))
  let a = valueAtRank(hist, lo)
  let b = valueAtRank(hist, hi)
  return a + (b - a) * (index - Double(lo))
}

private func valueAtRank(_ hist: [Int], _ rank: Int) -> Double {
  var seen = 0
  for v in hist.indices {
    seen += hist[v]
    if seen > rank { return Double(v) }
  }
  return Double(hist.count - 1)
}

func histogram(_ pixels: [UInt8]) -> [Int] {
  var hist = [Int](repeating: 0, count: 256)
  for p in pixels { hist[Int(p)] += 1 }
  return hist
}

enum Lines {
  static let GAP = 0.15  // row gaps up to this (in line heights) are inside a line

  /// Row ranges [top, bottom) that hold a line of text. Thin bands next to a line (dots, vowel marks) join it, thin
  /// bands farther away are lines of smaller print (or specks, if very thin); a cut-off piece of another line at the
  /// top or bottom edge is dropped.
  static func textBands(_ ink: Mask) -> [[Int]] {
    let h = ink.height
    let w = ink.width
    let rows = (0..<h).map { Double(ink.rowCount($0)) > max(1.0, 0.003 * Double(w)) }
    var runs = Bidi.runs(rows, { $0 }).map { [$0.0, $0.1] }
    if runs.isEmpty { return [] }
    var tallest = runs.map { $0[1] - $0[0] }.max() ?? 0
    var joined = [runs[0]]  // small gaps are inside a line (between letters, dots and marks)
    for r in runs.dropFirst() {
      if Double(r[0] - joined[joined.count - 1][1]) <= max(1.0, GAP * Double(tallest)) {
        joined[joined.count - 1][1] = r[1]
      } else {
        joined.append(r)
      }
    }
    runs = joined
    tallest = runs.map { $0[1] - $0[0] }.max() ?? 0
    var bands = runs.filter { Double($0[1] - $0[0]) >= 0.4 * Double(tallest) }
    var lines: [[Int]] = []
    // thin runs, tallest first (a stable sort, as in Python)
    for r in runs.filter({ Double($0[1] - $0[0]) < 0.4 * Double(tallest) }).sortedBy({ $0[0] - $0[1] }) {
      let (a, b) = (r[0], r[1])
      var near = 0
      for k in bands.indices where max(a - bands[k][1], bands[k][0] - b) < max(a - bands[near][1], bands[near][0] - b) { near = k }
      if Double(max(a - bands[near][1], bands[near][0] - b)) <= 0.5 * Double(bands[near][1] - bands[near][0]) {  // dots and marks of the closest line
        bands[near][0] = min(bands[near][0], a)
        bands[near][1] = max(bands[near][1], b)
      } else if Double(b - a) >= 0.25 * Double(tallest) {  // a line of smaller print
        lines.append([a, b])
      }
    }
    bands += lines
    bands.sort { $0[0] < $1[0] || ($0[0] == $1[0] && $0[1] < $1[1]) }
    let full = bands.filter { !(($0[0] == 0 || $0[1] == h) && Double($0[1] - $0[0]) < 0.75 * Double(tallest)) }
    return full.isEmpty ? bands : full
  }
}
