// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/layout/analyze.py, layout/assets.py, lines/detect.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin; the layout model is optional (Ketab Gooya); ported from Kotlin to Swift
// without the layout model, and so without pictures and tables. See NOTICE in the repository root.
import Foundation

/// The models book mode runs on every page. They are freed when nothing holds this any more.
final class BookModels {
  let reader: KetabOcr  // with the line finder
  let couplets: CoupletModel
  let english: EnglishReader?

  init(reader: KetabOcr, couplets: CoupletModel, english: EnglishReader? = nil) {
    self.reader = reader
    self.couplets = couplets
    self.english = english
  }
}

/// Page image in, structured page out:
/// 1. lines: the line finder boxes every text line;
/// 2. text: Ketab OCR reads every line; lines it reads as English go to the English reader too;
/// 3. layout: rules give roles, reading order and paragraph starts; the footnote separator rule and the watermark
///    test adjust roles; the couplet model pairs the halves of verse lines.
enum Analyze {
  private static let CODE_CHARS = "[\\x20-\\x7e“”’‘]"
  private static let CODE_LINE = Rx("^\(CODE_CHARS)*[=()\\[\\]{}:;#\"']\(CODE_CHARS)*$")
  private static let STATEMENT = Rx(
    "^\(CODE_CHARS)*(\(Py.W)\\s*[-+*/%]?=\\s*\\S|^\\s*(import|from|def|class|return|#include|public|private)\\b|;\\s*$)\(CODE_CHARS)*$")
  private static let NEVER_VERSE: Set<Role> = [.CODE, .TABLE, .FIGURE_TEXT, .PAGE_NUMBER]
  private static let WATERMARK_LO = 205.0  // faint grey print: no real line falls in this band
  private static let WATERMARK_HI = 235.0
  private static let SNIPPET_LINES = 8.0
  private static let FEW_LINES = 2
  private static let DIGITS = "[0-9۰-۹٠-٩]+"
  private static let PAGE_OF = Rx(
    "^[\\s\\-–—]*(?:(?:صفحه|page)\\s*\(DIGITS)(?:\\s*(?:از|of|/)\\s*\(DIGITS))?|\(DIGITS)\\s*(?:از|of)\\s*\(DIGITS))[\\s\\-–—]*$",
    ignoreCase: true)

  /// What the models see on a page, before any layout decision.
  struct Detections {
    var boxes: [Box]
    var texts: [String]  // logical order
    var visuals: [String]  // visual order, as the reader saw the line
    var confidences: [Float]  // how sure the reader was of each line
    var english: Set<Int>  // lines read by the English reader
  }

  /// `gray`: the page as an 8-bit picture.
  static func analyzePage(_ models: BookModels, _ name: String, _ gray: Gray, _ source: Source? = nil) throws -> Page {
    try buildPage(name, gray, detect(models, gray), models.couplets, source)
  }

  static func detect(_ models: BookModels, _ gray: Gray) throws -> Detections {
    let found = try models.reader.detectLines(gray).map { [$0.x0, $0.y0, $0.x1, $0.y1] }
    var det = try read(models, gray, Boxes.partOverlaps(found, gray))
    if let joined = Boxes.verseRows(det.boxes, det.texts) {  // a page of couplets with half-lines in pieces: read the joined lines
      det = try read(models, gray, joined)
    }
    return det
  }

  private static func read(_ models: BookModels, _ gray: Gray, _ boxes: [Box]) throws -> Detections {
    let crops = boxes.map { lineCrop(gray, $0) }
    let reads = try models.reader.recognize(crops, crop: true, split: false)
    var det = Detections(
      boxes: boxes, texts: reads.map { $0.text }, visuals: reads.map { $0.visual }, confidences: reads.map { $0.confidence }, english: [])
    if let reader = models.english {
      for (i, r) in reads.enumerated() where EnglishReader.looksEnglish(r.visual) {
        let (text, confidence) = try reader.read(crops[i])
        if !text.isEmpty && confidence > Double(r.confidence) {
          det.texts[i] = text
          det.visuals[i] = text
          det.confidences[i] = Float(confidence)
          det.english.insert(i)
        }
      }
    }
    return det
  }

  /// The line with a margin: 0.3 line heights left and right, 0.1 above and below; past the image's edge the margin
  /// is paper, as the reader saw in training.
  static func lineCrop(_ gray: Gray, _ b: Box) -> Gray {
    let h = max(4.0, b[3] - b[1])
    let want = [pyRound(b[0] - 0.3 * h), pyRound(b[1] - 0.1 * h), pyRound(b[2] + 0.3 * h), pyRound(b[3] + 0.1 * h)]
    let x0 = max(0, want[0])
    let y0 = max(0, want[1])
    let x1 = min(gray.width, want[2])
    let y1 = min(gray.height, want[3])
    let crop = gray.crop(x0, y0, max(x0, x1), max(y0, y1))
    let pad = [y0 - want[1], want[3] - y1, x0 - want[0], want[2] - x1]  // top, bottom, left, right
    if crop.width > 0 && crop.height > 0 && pad.contains(where: { $0 > 0 }) {
      let paper = toInt(percentile(histogram(crop.data), crop.data.count, 90.0))
      return crop.framed(max(0, pad[0]), max(0, pad[1]), max(0, pad[2]), max(0, pad[3]), UInt8(min(255, max(0, paper))))
    }
    return crop
  }

  static func buildPage(_ name: String, _ gray: Gray, _ det: Detections, _ couplets: CoupletModel, _ source: Source?) throws -> Page {
    let layout: Structure
    var roles: [Role]
    if fewLines(det.boxes, gray.height) {
      layout = plain(det.boxes)
      roles = layout.roles
    } else {
      layout = try structure(det.boxes, det.texts, gray, couplets)
      roles = layout.roles
      for i in roles.indices where PAGE_OF.matches(det.texts[i]) { roles[i] = .PAGE_NUMBER }
    }
    let lines = det.boxes.indices.map { i -> Line in
      Line(
        det.boxes[i].map { pyRound($0) }, det.texts[i], det.visuals[i], roles[i], layout.starts.contains(i),
        reader: det.english.contains(i) ? "english" : "ketab", confidence: Double(det.confidences[i]))
    }
    return Page(
      name, gray.width, gray.height, lines, layout.order, layout.pairs, [], source: source, entries: layout.entries,
      rules: PrintedLines.find(gray))
  }

  struct Structure {
    let roles: [Role]
    let order: [Int]
    let starts: Set<Int>
    let pairs: [(Int, Int)]
    let entries: [(Int, Int)]
  }

  /// Roles, reading order, paragraph starts and couplets from the lines and their text.
  static func structure(_ boxes: [Box], _ texts: [String], _ gray: Gray, _ couplets: CoupletModel) throws -> Structure {
    let width = Double(gray.width)
    let height = Double(gray.height)
    var hints: [Int: Role] = [:]
    for i in boxes.indices { hints[i] = .BODY }  // what the layout detector would say; there is none
    let base = Rules.layout(boxes, texts, width, height, hints, [])
    var roles = boxes.indices.map { base.roles[$0] ?? .BODY }
    if !boxes.isEmpty {
      let rules = Footnotes.separatorRules(gray)
      let spread = Rules.splitSpread(boxes, width, height)
      for ids in spread.map({ [$0.0, $0.1] }) ?? [Array(boxes.indices)] {  // each page on its own
        var mine: [Int: Role] = [:]
        for (k, i) in ids.enumerated() { mine[k] = roles[i] }
        let found = Footnotes.applySeparatorRule(mine, ids.map { boxes[$0] }, gray, rules, [])
        for (k, i) in ids.enumerated() { roles[i] = found[k] ?? roles[i] }
      }
      dropWatermarks(&roles, boxes, gray)
      extendCode(&roles, boxes, texts)
    }
    let found = try couplets.pairs(boxes, texts, width, height, base)
    let pairs = verse(found, roles, base, texts)
    for (a, b) in pairs {
      roles[a] = .POETRY
      roles[b] = .POETRY
    }
    let order = pairsInOrder(base.order, pairs.filter { rtl(texts[$0.0]) && rtl(texts[$0.1]) })
    return Structure(roles: roles, order: order, starts: base.starts, pairs: pairs, entries: base.entries)
  }

  /// An image of at most FEW_LINES lines stacked one above the other (a screenshot crop, a button, a lone number), no
  /// taller than SNIPPET_LINES line heights. Book rules (page numbers, list marks, blocks, pictures) misread such
  /// crops. Two lines side by side (a couplet) are not.
  private static func fewLines(_ boxes: [Box], _ height: Int) -> Bool {
    if boxes.isEmpty || boxes.count > FEW_LINES || Double(height) > SNIPPET_LINES * lineHeight(boxes) { return false }
    if boxes.count == 2 {
      let two = boxes.sortedBy { $0[1] }
      if two[1][1] < two[0][3] - 0.3 * (two[0][3] - two[0][1]) { return false }
    }
    return true
  }

  /// Lines top to bottom, all body text, one paragraph.
  private static func plain(_ boxes: [Box]) -> Structure {
    let order = boxes.indices.sortedBy { boxes[$0][1] }
    return Structure(roles: boxes.map { _ in Role.BODY }, order: order, starts: [order[0]], pairs: [], entries: [])
  }

  /// More Persian or Arabic letters than Latin ones: a line read right to left.
  private static func rtl(_ text: String) -> Bool {
    let arabic = text.countChars { (0x0600...0x06FF).contains($0.value) }
    let latin = text.countChars { (0x41...0x5A).contains($0.value) || (0x61...0x7A).contains($0.value) }
    return arabic > latin
  }

  /// The reading order with each couplet as right half then left half, where the first of the two stood. The rules
  /// may have missed a couplet the model found, ordering its halves as two separate lines. Only right-to-left pairs
  /// are passed in: Latin side-by-side lines (answer options) keep the rules' order.
  private static func pairsInOrder(_ order: [Int], _ pairs: [(Int, Int)]) -> [Int] {
    var out = order
    for (right, left) in pairs {
      guard let a = out.firstIndex(of: right), let b = out.firstIndex(of: left) else { continue }
      let at = min(a, b)
      out = out.filter { $0 != right && $0 != left }
      out.insert(contentsOf: [right, left], at: at)
    }
    return out
  }

  /// Code the rules missed: stacked statements are a code block, and program-like lines next to code are code.
  private static func extendCode(_ roles: inout [Role], _ boxes: [Box], _ texts: [String]) {
    let h = lineHeight(boxes)
    func stacked(_ i: Int, _ j: Int) -> Bool {
      let b = boxes[i]
      let c = boxes[j]
      return min(b[2], c[2]) - max(b[0], c[0]) > 0 && max(b[1] - c[3], c[1] - b[3]) < 0.8 * h
    }
    let plainText: Set<Role> = [.BODY, .FOOTNOTE, .CAPTION]
    let statements = roles.indices.filter { plainText.contains(roles[$0]) && STATEMENT.matches(texts[$0]) }
    for i in statements where statements.contains(where: { $0 != i && stacked(i, $0) }) { roles[i] = .CODE }
    let never: Set<Role> = [.CODE, .HEADING, .PAGE_NUMBER, .HEADER]
    var grew = true
    while grew {
      grew = false
      let code = roles.indices.filter { roles[$0] == .CODE }
      for i in roles.indices {
        if never.contains(roles[i]) || !CODE_LINE.matches(texts[i]) { continue }
        if code.contains(where: { stacked(i, $0) }) {
          roles[i] = .CODE
          grew = true
        }
      }
    }
  }

  /// The model's couplets, minus lines that can't be verse, and none when the paired rows don't rhyme.
  private static func verse(_ found: [(Int, Int)], _ roles: [Role], _ base: Rules.Layout, _ texts: [String]) -> [(Int, Int)] {
    var inEntry: Set<Int> = []
    for e in base.entries {
      inEntry.insert(e.0)
      inEntry.insert(e.1)
    }
    func can(_ i: Int) -> Bool { !NEVER_VERSE.contains(roles[i]) && !inEntry.contains(i) }
    let pairs = found.filter { can($0.0) && can($0.1) }
    return Rules.isVerse(pairs, texts) == false ? [] : pairs
  }

  /// Faint repeated watermark text (light grey) on a page that also has dark text is not part of the book.
  private static func dropWatermarks(_ roles: inout [Role], _ boxes: [Box], _ gray: Gray) {
    let ink = boxes.map { b -> Double in
      let x0 = max(0, toInt(b[0]))
      let y0 = max(0, toInt(b[1]))
      let x1 = min(gray.width, toInt(b[2]))
      let y1 = min(gray.height, toInt(b[3]))
      if !(b[3] > b[1] && b[2] > b[0] && x1 > x0 && y1 > y0) { return 255.0 }
      var hist = [Int](repeating: 0, count: 256)
      for y in y0..<y1 {
        for x in x0..<x1 { hist[gray[x, y]] += 1 }
      }
      return percentile(hist, (x1 - x0) * (y1 - y0), 3.0)
    }
    if (ink.min() ?? 255.0) >= 150 { return }
    for i in roles.indices where WATERMARK_LO < ink[i] && ink[i] < WATERMARK_HI { roles[i] = .OTHER }
  }
}
