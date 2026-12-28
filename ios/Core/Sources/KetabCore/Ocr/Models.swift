// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/couplets.py and english.py
// (Apache-2.0, https://github.com/iw4p/ketab-ocr). Modified: ported from Python to Kotlin, and ported from Kotlin to
// Swift; the layout detector and the table model, which Ketab Gooya does not use, are left out. See NOTICE in the
// repository root.
import Foundation

/// A second reader for lines Ketab OCR read as (mostly) Latin: PaddleOCR's English PP-OCRv5 mobile recognizer.
final class EnglishReader {
  private let session: Model
  private let characters: [String]
  private static let INPUT = "x"  // the name of the model's only input

  private static let PERSIAN_LETTER = "[ء-يپچژکگی]"
  private static let LATIN = Rx("[A-Za-z]")
  private static let PERSIAN = Rx(PERSIAN_LETTER)
  private static let PERSIAN_WORD = Rx("\(PERSIAN_LETTER){3}")
  static let LINE_HEIGHT = 48
  static let MIN_WIDTH = 320
  static let MAX_WIDTH = 3200

  init(_ model: URL, threads: Int = 0) throws {
    let opened = try Model(model, threads: threads, small: true)
    guard let json = opened.note("characters"), let chars = try JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String]
    else { throw Failure("the English reader does not name its letters") }
    session = opened
    characters = [""] + chars + [" "]  // CTC blank first, space last
  }

  /// At least 3 Latin letters, Latin >= 70% of the letters, and no Persian word (3+ Persian letters in a row).
  static func looksEnglish(_ text: String) -> Bool {
    let latin = LATIN.findAll(text).count
    let persian = PERSIAN.findAll(text).count
    return latin >= 3 && Double(latin) >= 0.7 * Double(latin + persian) && !PERSIAN_WORD.containsMatchIn(text)
  }

  /// One line crop (8-bit) -> (text, confidence: mean probability of the kept characters).
  func read(_ gray: Gray) throws -> (String, Double) {
    let h = gray.height
    let w = gray.width
    if h == 0 || w == 0 { return ("", 0.0) }
    let lineHeight = EnglishReader.LINE_HEIGHT
    let wide = Double(lineHeight) * Double(w) / Double(h)
    let width = max(EnglishReader.MIN_WIDTH, min(EnglishReader.MAX_WIDTH, toInt(wide)))
    let resizedW = min(width, toInt(wide.rounded(.up)))
    let pixels = Img.resizeLinear(gray, resizedW, lineHeight).data
    var x = [Float](repeating: 0, count: 3 * lineHeight * width)
    for y in 0..<lineHeight {
      for xx in 0..<resizedW {
        let gray: Float = Float(pixels[y * resizedW + xx]) / 255
        let v: Float = (gray - 0.5) / 0.5
        for c in 0..<3 { x[(c * lineHeight + y) * width + xx] = v }
      }
    }
    let result = try session.run([EnglishReader.INPUT: Tensor.floats(x, [1, 3, lineHeight, width])])
    guard let name = session.outputs.first, let out = result[name], out.shape.count == 3
    else { throw Failure("the English reader gave no answer") }
    let frames = out.shape[1]
    let classes = out.shape[2]
    let probs = out.floats()
    var text = ""
    var sum = 0.0
    var kept = 0
    var prev = -1
    for t in 0..<frames {
      var best = 0
      for c in until(1, classes) where probs[t * classes + c] > probs[t * classes + best] { best = c }
      if best != prev && best != 0 {
        text += best < characters.count ? characters[best] : ""
        sum += Double(probs[t * classes + best])
        kept += 1
      }
      prev = best
    }
    return (text.trim(), kept > 0 ? sum / Double(kept) : 0.0)
  }
}

/// Couplet pairing: a small transformer over a page's lines that says which line is the other half of which. It sees
/// every line's geometry, a few text cues and the rules' own answer; two lines are a couplet when each points to the
/// other. (The Android app can also tell it the layout detector's regions; Ketab Gooya has no layout detector, so
/// every line is told to lie in no region.)
final class CoupletModel {
  private let session: Model

  private static let ROLES = ["body", "heading", "header", "pagenum", "footnote", "poetry", "caption", "table", "figure_text", "other"]
  private static let REGIONS = 11  // the kinds of region the layout detector knows
  private static let FIGURE_TAG = Rx("^(شکل|جدول|نمودار|تصویر|عکس|نقشه)")
  private static let NUMBERS_ONLY = Rx("[\\s\\-–—()\\[\\]۰-۹٠-٩0-9.:/]+")
  private static let NUMBERED = Rx("^[۰-۹0-9]+\\s*[.\\-)]")
  private static let N_BASE = 33 + REGIONS + 2
  static let N_FEATURES = N_BASE + ROLES.count + 3
  static let N_PAIRWISE = 10

  init(_ model: URL, threads: Int = 0) throws {
    session = try Model(model, threads: threads, small: true)
  }

  /// -> [(right half, left half)]
  func pairs(_ boxes: [Box], _ texts: [String], _ width: Double, _ height: Double, _ rules: Rules.Layout) throws -> [(Int, Int)] {
    let n = boxes.count
    if n < 2 { return [] }
    let (f, g) = CoupletModel.features(boxes, texts, width, height, rules)
    let result = try session.run([
      "lines": Tensor.floats(f, [1, n, CoupletModel.N_FEATURES]), "pairwise": Tensor.floats(g, [1, n, n, CoupletModel.N_PAIRWISE]),
    ])
    guard let name = session.outputs.first, let scores = result[name]?.floats(), scores.count >= n * (n + 1)
    else { throw Failure("the couplet model gave no answer") }  // [n, n + 1]; column n = no partner
    let partner = (0..<n).map { i -> Int in
      var best = 0
      for j in 1...n where scores[i * (n + 1) + j] > scores[i * (n + 1) + best] { best = j }
      return best
    }
    return (0..<n).filter { i in partner[i] < n && partner[partner[i]] == i && i < partner[i] }.map { i -> (Int, Int) in
      let two = [i, partner[i]].sortedBy { -boxes[$0][2] }
      return (two[0], two[1])
    }
  }

  static func features(_ boxes: [Box], _ texts: [String], _ width: Double, _ height: Double, _ rules: Rules.Layout) -> ([Float], [Float]) {
    let n = boxes.count
    let hm = max(4.0, lineHeight(boxes))
    let x0 = boxes.map { $0[0] }
    let y0 = boxes.map { $0[1] }
    let x1 = boxes.map { $0[2] }
    let y1 = boxes.map { $0[3] }
    let cx = (0..<n).map { (x0[$0] + x1[$0]) / 2 }
    let cy = (0..<n).map { (y0[$0] + y1[$0]) / 2 }
    let w = (0..<n).map { x1[$0] - x0[$0] }
    let h = (0..<n).map { y1[$0] - y0[$0] }
    let tx0 = percentile(x0, 10.0)
    let tx1 = percentile(x1, 90.0)
    let ty0 = y0.min() ?? 0
    let ty1 = y1.max() ?? 0
    let th = max(1.0, ty1 - ty0)
    let medianW = median(w)
    let nf = N_FEATURES
    var f = [Float](repeating: 0, count: n * nf)
    func set(_ i: Int, _ k: Int, _ v: Double) { f[i * nf + k] = Float(v) }
    func clip(_ v: Double, _ lo: Double, _ hi: Double) -> Double { min(max(v, lo), hi) }
    for i in 0..<n {
      set(i, 0, x0[i] / width)
      set(i, 1, x1[i] / width)
      set(i, 2, y0[i] / height)
      set(i, 3, y1[i] / height)
      set(i, 4, w[i] / width)
      set(i, 5, clip(h[i] / hm / 3, 0.0, 3.0))
      set(i, 6, cx[i] / width)
      set(i, 7, cy[i] / height)
      set(i, 8, clip((tx1 - x1[i]) / hm / 10, -1.0, 3.0))
      set(i, 9, clip((x0[i] - tx0) / hm / 10, -1.0, 3.0))
      set(i, 10, (y0[i] - ty0) / th)
      set(i, 11, (ty1 - y1[i]) / th)
      set(i, 12, clip(w[i] / max(1.0, medianW), 0.0, 3.0))
      var up: [Int] = []
      var down: [Int] = []
      for j in 0..<n where j != i {
        let overlap = (min(x1[j], x1[i]) - max(x0[j], x0[i])) > 0.3 * min(w[j], w[i])
        if overlap && y1[j] <= cy[i] { up.append(j) }
        if overlap && y0[j] >= cy[i] { down.append(j) }
      }
      let above = up.maxBy { y1[$0] }  // first of the lowest of those above, like argmax
      let below = down.minBy { y0[$0] }
      set(i, 13, above.map { clip((y0[i] - y1[$0]) / hm / 5, 0.0, 3.0) } ?? 3.0)
      set(i, 14, below.map { clip((y0[$0] - y1[i]) / hm / 5, 0.0, 3.0) } ?? 3.0)
      let row = (0..<n).filter { abs(cy[$0] - cy[i]) < 0.5 * hm }
      set(i, 15, Double(row.count) / 4.0)
      set(i, 16, Double(row.countIf { x1[$0] > x1[i] }) / 4.0)
      set(i, 17, clip(median(row.map { h[$0] }) / max(1.0, h[i]), 0.0, 3.0))
      if let j = above {
        set(i, 18, clip((x1[j] - x1[i]) / hm / 5, -3.0, 3.0))
        set(i, 19, clip((x0[i] - x0[j]) / hm / 5, -3.0, 3.0))
        set(i, 20, clip(h[j] / max(1.0, h[i]), 0.0, 3.0))
      }
      if let j = below {
        set(i, 21, clip((x1[j] - x1[i]) / hm / 5, -3.0, 3.0))
        set(i, 22, clip(h[j] / max(1.0, h[i]), 0.0, 3.0))
      }
      let t = texts[i].trim()
      let chars = t.chars
      let length = chars.count
      set(i, 23, t.isEmpty ? 0.0 : 1.0)
      set(i, 24, Double(min(length, 200)) / 100.0)
      set(i, 25, !t.isEmpty && NUMBERS_ONLY.matches(t) ? 1.0 : 0.0)
      set(i, 26, chars.first.map { $0.isIn("-–—•▪*") } == true ? 1.0 : 0.0)
      set(i, 27, NUMBERED.containsMatchIn(t) ? 1.0 : 0.0)
      set(i, 28, FIGURE_TAG.containsMatchIn(t) ? 1.0 : 0.0)
      set(i, 29, t.endsWith(":") ? 1.0 : 0.0)
      set(i, 30, Double(chars.countIf { $0.value < 128 && $0.isLetter }) / Double(max(1, length)))
      set(i, 31, width / height)
      set(i, 32, Double(n) / 100.0)
      set(i, 33 + REGIONS, 1.0)  // in no region of the layout detector
    }
    // the rules' answer as input: the model learned where to trust it
    var position: [Int: Int] = [:]
    for (k, i) in rules.order.enumerated() { position[i] = k }
    var partner: [Int: Int] = [:]
    for (a, b) in rules.pairs { partner[a] = b }
    for (a, b) in rules.pairs { partner[b] = a }
    for i in 0..<n {
      let role = rules.roles[i]?.rawValue ?? "body"
      set(i, N_BASE + max(0, ROLES.firstIndex(of: role) ?? 0), 1.0)
      set(i, N_BASE + ROLES.count, rules.starts.contains(i) ? 1.0 : 0.0)
      set(i, N_BASE + ROLES.count + 1, partner[i] != nil ? 1.0 : 0.0)
      set(i, N_BASE + ROLES.count + 2, Double(position[i] ?? n) / Double(max(1, n)))
    }
    let np = N_PAIRWISE
    var g = [Float](repeating: 0, count: n * n * np)
    func gi(_ i: Int, _ j: Int, _ k: Int) -> Int { (i * n + j) * np + k }
    for k in until(0, rules.order.count - 1) { g[gi(rules.order[k], rules.order[k + 1], 8)] = 1 }
    for (p, q) in partner { g[gi(p, q, 9)] = 1 }
    for i in 0..<n {
      for j in 0..<n {
        g[gi(i, j, 0)] = Float((cx[j] - cx[i]) / width)
        g[gi(i, j, 1)] = Float((cy[j] - cy[i]) / height)
        g[gi(i, j, 2)] = Float(clip((y0[j] - y1[i]) / hm / 5, -3.0, 3.0))
        g[gi(i, j, 3)] = Float(clip((x1[j] - x0[i]) / hm / 10, -3.0, 3.0))
        let minW = max(1.0, min(w[i], w[j]))
        let minH = max(1.0, min(h[i], h[j]))
        g[gi(i, j, 4)] = Float(clip((min(x1[i], x1[j]) - max(x0[i], x0[j])) / minW, -2.0, 1.0))
        g[gi(i, j, 5)] = Float(clip((min(y1[i], y1[j]) - max(y0[i], y0[j])) / minH, -2.0, 1.0))
        g[gi(i, j, 6)] = Float(clip((x1[j] - x1[i]) / hm / 10, -3.0, 3.0))
        g[gi(i, j, 7)] = Float(clip((x0[j] - x0[i]) / hm / 10, -3.0, 3.0))
      }
    }
    return (f, g)
  }
}
