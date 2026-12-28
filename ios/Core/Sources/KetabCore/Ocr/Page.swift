// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/page.py, roles.py and geometry.py (Apache-2.0,
// https://github.com/iw4p/ketab-ocr). Modified: ported from Python to Kotlin, and ported from Kotlin to Swift.
// See NOTICE in the repository root.
import Foundation

/// What a line is on the page.
enum Role: String {
  case BODY = "body"
  case HEADING = "heading"
  case HEADER = "header"  // running header (book or chapter title repeated at the top of pages)
  case PAGE_NUMBER = "pagenum"
  case FOOTNOTE = "footnote"
  case POETRY = "poetry"  // one half of a couplet
  case CAPTION = "caption"
  case TABLE = "table"  // text inside a table
  case FIGURE_TEXT = "figure_text"  // text inside a picture or chart
  case CODE = "code"  // program code, kept as printed
  case OTHER = "other"  // ornaments, watermarks: not part of the text

  /// Lines that never go into the running text.
  static let OUT_OF_FLOW: Set<Role> = [.HEADER, .PAGE_NUMBER, .FIGURE_TEXT, .OTHER, .TABLE]
}

/// A box `(x0, y0, x1, y1)` in page pixels, y downwards.
typealias Box = [Double]

final class Line {
  let box: [Int]
  private(set) var text: String  // logical (reading) order
  private(set) var visual: String  // left-to-right as printed
  var role: Role
  var start: Bool  // starts a paragraph (or a heading, footnote, couplet)
  let reader: String  // "english" when the English reader's text was kept
  let confidence: Double?  // how sure the reader was
  private(set) var checked: Bool  // the line was looked at, and corrected or not

  init(_ box: [Int], _ text: String, _ visual: String, _ role: Role = .BODY, _ start: Bool = false, reader: String = "ketab", confidence: Double? = nil, checked: Bool = false) {
    self.box = box
    self.text = text
    self.visual = visual
    self.role = role
    self.start = start
    self.reader = reader
    self.confidence = confidence
    self.checked = checked
  }

  /// The reader was unsure of this line, and it goes into the running text.
  var unsure: Bool {
    guard let c = confidence else { return false }
    return !checked && !text.isEmpty && c < Line.LOW_CONFIDENCE && !Role.OUT_OF_FLOW.contains(role)
  }

  /// The line was looked at: `correction` is its text, right as it was or corrected.
  func check(_ correction: String) {
    checked = true
    if correction == text { return }
    text = correction
    visual = reader == "english" ? correction : Bidi.visualLabel(correction)
  }

  /// Below this mean letter confidence a line is marked for checking.
  static let LOW_CONFIDENCE = 0.85
}

final class Asset {
  let label: String  // picture, table, formula, ornament
  let box: [Int]
  let file: String  // image file name inside the book's assets
  let score: Double
  var cells: [[String]]  // tables: rows of cells, right to left
  var spans: [[[Int]]]  // tables: (rowspan, colspan) per cell (empty: all 1x1)
  var captionLines: [Int]
  let text: Bool  // a picture made mostly of text lines: its lines are output too

  init(_ label: String, _ box: [Int], _ file: String, _ score: Double, cells: [[String]] = [], spans: [[[Int]]] = [], captionLines: [Int] = [], text: Bool = false) {
    self.label = label
    self.box = box
    self.file = file
    self.score = score
    self.cells = cells
    self.spans = spans
    self.captionLines = captionLines
    self.text = text
  }
}

/// Where a page came from (PDF pages only).
struct Source {
  let pdf: String
  let index: Int  // 0-based page index in the PDF
  let scale: Double  // pixels per PDF point of the rendered image
  let hasText: Bool  // the PDF page already carries real text
  let scan: Bool  // the page is one big image
}

final class Page {
  let name: String
  let width: Int
  let height: Int
  let lines: [Line]
  let order: [Int]
  var pairs: [(Int, Int)]  // couplets: (right half, left half)
  let assets: [Asset]
  let source: Source?
  let entries: [(Int, Int)]  // contents rows: (title, page number)
  let rules: [[Double]]  // printed lines such as the one above the footnotes: x0, x1, y as shares of the page

  init(_ name: String, _ width: Int, _ height: Int, _ lines: [Line], _ order: [Int], _ pairs: [(Int, Int)] = [], _ assets: [Asset] = [], source: Source? = nil, entries: [(Int, Int)] = [], rules: [[Double]] = []) {
    self.name = name
    self.width = width
    self.height = height
    self.lines = lines
    self.order = order
    self.pairs = pairs
    self.assets = assets
    self.source = source
    self.entries = entries
    self.rules = rules
  }

  func inOrder() -> [Line] { order.map { lines[$0] } }

  func toJson() -> [String: Any] {
    let lineList = lines.map { l -> [String: Any] in
      var o: [String: Any] = ["box": l.box, "text": l.text, "visual": l.visual, "role": l.role.rawValue, "start": l.start, "reader": l.reader]
      if let c = l.confidence, c.isFinite { o["confidence"] = c }
      if l.checked { o["checked"] = true }
      return o
    }
    let assetList = assets.map { a -> [String: Any] in
      ["label": a.label, "box": a.box, "file": a.file, "score": a.score, "cells": a.cells, "spans": a.spans, "caption_lines": a.captionLines, "text": a.text]
    }
    var o: [String: Any] = [
      "name": name, "width": width, "height": height, "lines": lineList, "order": order,
      "pairs": pairs.map { [$0.0, $0.1] }, "assets": assetList,
      "entries": entries.map { [$0.0, $0.1] }, "rules": rules,
    ]
    if let s = source {
      let d: [String: Any] = ["pdf": s.pdf, "index": s.index, "scale": s.scale, "has_text": s.hasText, "scan": s.scan]
      o["source"] = d
    } else {
      o["source"] = NSNull()
    }
    return o
  }

  static func fromJson(_ d: [String: Any]) throws -> Page {
    func int(_ a: Any?) -> Int { (a as? NSNumber)?.intValue ?? 0 }
    func ints(_ a: Any?) -> [Int] { (a as? [Any] ?? []).map { int($0) } }
    func pairs(_ a: Any?) -> [(Int, Int)] { (a as? [Any] ?? []).map { ints($0) }.filter { $0.count == 2 }.map { ($0[0], $0[1]) } }
    guard let name = d["name"] as? String, let lineList = d["lines"] as? [[String: Any]], let assetList = d["assets"] as? [[String: Any]]
    else { throw Failure("a saved page is broken") }
    var lines: [Line] = []
    for x in lineList {
      guard let text = x["text"] as? String, let visual = x["visual"] as? String, let role = Role(rawValue: x["role"] as? String ?? "")
      else { throw Failure("a saved page is broken") }
      lines.append(Line(
        ints(x["box"]), text, visual, role, x["start"] as? Bool ?? false, reader: x["reader"] as? String ?? "ketab",
        confidence: (x["confidence"] as? NSNumber)?.doubleValue, checked: x["checked"] as? Bool ?? false))
    }
    let assets = assetList.map { a -> Asset in
      Asset(
        a["label"] as? String ?? "", ints(a["box"]), a["file"] as? String ?? "", (a["score"] as? NSNumber)?.doubleValue ?? 0,
        cells: a["cells"] as? [[String]] ?? [], spans: (a["spans"] as? [[Any]] ?? []).map { row in row.map { ints($0) } },
        captionLines: ints(a["caption_lines"]), text: a["text"] as? Bool ?? false)
    }
    var source: Source?
    if let s = d["source"] as? [String: Any] {
      source = Source(
        pdf: s["pdf"] as? String ?? "", index: int(s["index"]), scale: (s["scale"] as? NSNumber)?.doubleValue ?? 1,
        hasText: s["has_text"] as? Bool ?? false, scan: s["scan"] as? Bool ?? false)
    }
    let rules = (d["rules"] as? [[Any]] ?? []).map { r in r.map { ($0 as? NSNumber)?.doubleValue ?? 0 } }.filter { $0.count == 3 }
    return Page(
      name, int(d["width"]), int(d["height"]), lines, ints(d["order"]), pairs(d["pairs"]), assets,
      source: source, entries: pairs(d["entries"]), rules: rules)
  }
}

// ---------------------------------------------------------------- geometry (geometry.py) and numpy helpers

func containsCenter(_ outer: [Double], _ inner: [Double]) -> Bool {
  let cx = (inner[0] + inner[2]) / 2
  let cy = (inner[1] + inner[3]) / 2
  return outer[0] <= cx && cx <= outer[2] && outer[1] <= cy && cy <= outer[3]
}

func area(_ b: [Double]) -> Double { max(0.0, b[2] - b[0]) * max(0.0, b[3] - b[1]) }

func iou(_ a: [Double], _ b: [Double]) -> Double {
  let w = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
  let h = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
  let inter = w * h
  let union = area(a) + area(b) - inter
  return union > 0 ? inter / union : 0.0
}

/// Typical text height: the median height of line-shaped boxes (at least 3x wider than tall), else of all boxes.
func lineHeight(_ boxes: [[Double]]) -> Double {
  if boxes.isEmpty { return 0.0 }
  let long = boxes.filter { $0[2] - $0[0] > 3 * ($0[3] - $0[1]) }.map { $0[3] - $0[1] }
  return median(long.isEmpty ? boxes.map { $0[3] - $0[1] } : long)
}

extension Array where Element == Int {
  /// The numbers as doubles: a line's box as the rules want it.
  func d() -> [Double] { map(Double.init) }
}

/// numpy's median.
func median(_ values: [Double]) -> Double { percentile(values, 50.0) }

/// numpy's percentile (linear interpolation). Nothing gives 0.
func percentile(_ values: [Double], _ q: Double) -> Double {
  if values.isEmpty { return 0 }
  let a = values.sorted()
  let index = q / 100.0 * Double(a.count - 1)
  let lo = Int(index.rounded(.down))
  let hi = Int(index.rounded(.up))
  return a[lo] + (a[hi] - a[lo]) * (index - Double(lo))
}

/// Python's round (half to even) to an int.
func pyRound(_ v: Double) -> Int { toInt(v.rounded(.toNearestOrEven)) }

/// Kotlin's `toInt()`: towards zero, and never a crash for a number that is too big or not a number.
func toInt(_ v: Double) -> Int {
  if v.isNaN { return 0 }
  return Int(max(-9e15, min(9e15, v)))
}

/// Kotlin's `a until b`: empty when the end is not after the start.
func until(_ a: Int, _ b: Int) -> Range<Int> { a..<max(a, b) }

/// Kotlin's `a..b`: empty when the end is before the start.
func through(_ a: Int, _ b: Int) -> Range<Int> { a..<max(a, b + 1) }

extension Sequence {
  /// Kotlin's `sortedBy`: what is equal keeps its order.
  func sortedBy<K: Comparable>(_ key: (Element) -> K) -> [Element] {
    let keyed = enumerated().map { (at: $0.offset, key: key($0.element), value: $0.element) }
    return keyed.sorted { $0.key < $1.key || ($0.key == $1.key && $0.at < $1.at) }.map { $0.value }
  }

  /// The first of the smallest, as Kotlin's `minByOrNull`.
  func minBy<K: Comparable>(_ key: (Element) -> K) -> Element? {
    var best: (key: K, value: Element)?
    for x in self {
      let k = key(x)
      if best == nil || k < best!.key { best = (k, x) }
    }
    return best?.value
  }

  /// The first of the largest, as Kotlin's `maxByOrNull`.
  func maxBy<K: Comparable>(_ key: (Element) -> K) -> Element? {
    var best: (key: K, value: Element)?
    for x in self {
      let k = key(x)
      if best == nil || best!.key < k { best = (k, x) }
    }
    return best?.value
  }

  func countIf(_ test: (Element) -> Bool) -> Int { reduce(0) { $0 + (test($1) ? 1 : 0) } }
}

// Python's \w, \W, \d for str patterns, which ICU's regex does not have in that meaning (\w there also counts marks
// and joiners such as ZWNJ)
enum Py {
  static let W = "[\\p{L}\\p{N}_]"
  static let NW = "[^\\p{L}\\p{N}_]"
  static let D = "\\p{Nd}"
}
