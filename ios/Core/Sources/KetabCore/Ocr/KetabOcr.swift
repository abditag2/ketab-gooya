// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/ocr.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// One image's result: text in logical (reading) order, as printed left to right, and the mean letter confidence.
struct Recognition {
  let text: String
  let visual: String
  let confidence: Float
}

/// Persian OCR for printed text lines: the Swift counterpart of ketab-ocr's `KetabOCR` with its line finder.
///
/// An image holding several lines one above the other is read line by line (lines joined with "\n"); `split` false
/// reads it as one line; `crop` false uses the image exactly as given.
final class KetabOcr {
  static let LINE_HEIGHT = 48  // used when a model does not say which line height it reads
  static let BATCH_PIXELS = 64 * 1024
  static let PAD_RIGHT = 16  // blank columns after each line, as the model saw in training

  private let session: Model
  private let finder: LineFinder?
  let alphabet: [String]
  let lineHeight: Int

  init(_ reader: URL, _ lines: URL?, threads: Int = 0) throws {
    let model = try Model(reader, threads: threads, small: true)
    guard let json = model.note("alphabet"), let list = try JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String]
    else { throw Failure("the reader does not name its letters") }
    session = model
    alphabet = list
    lineHeight = model.note("line_height").flatMap { Int($0) } ?? KetabOcr.LINE_HEIGHT
    finder = try lines.map { try LineFinder(Model($0, threads: threads, small: true)) }
  }

  func detectLines(_ gray: Gray) throws -> [LineBox] { try finder?.detect(gray) ?? [] }

  func recognize(_ grays: [Gray], crop: Bool = true, split: Bool = true) throws -> [Recognition] {
    var groups: [Range<Int>] = []
    var inputs: [([Float], Int)] = []
    for gray in grays {
      let crops = crop ? Preprocess.lineCrops(gray, split) : [gray]
      groups.append(inputs.count..<(inputs.count + crops.count))
      for c in crops { inputs.append(Preprocess.scaleToHeight(c, lineHeight)) }
    }
    let lines = try recognizeLines(inputs)
    return groups.map { g -> Recognition in
      if g.count == 1 { return lines[g.lowerBound] }
      let parts = g.map { lines[$0] }.filter { !$0.text.isEmpty }
      if parts.isEmpty { return Recognition(text: "", visual: "", confidence: 0) }
      let sum = parts.reduce(0.0) { $0 + Double($1.confidence) }
      return Recognition(
        text: parts.map { $0.text }.joined(separator: "\n"), visual: parts.map { $0.visual }.joined(separator: "\n"),
        confidence: Float(sum / Double(parts.count)))
    }
  }

  private func recognizeLines(_ inputs: [([Float], Int)]) throws -> [Recognition] {
    var results = [Recognition](repeating: Recognition(text: "", visual: "", confidence: 0), count: inputs.count)
    for batch in batches(inputs.map { $0.1 }) {
      let width = roundUp((batch.map { inputs[$0].1 }.max() ?? 0) + KetabOcr.PAD_RIGHT, 4)
      var x = [Float](repeating: 0, count: batch.count * lineHeight * width)
      for (row, i) in batch.enumerated() {
        let pixels = inputs[i].0
        let w = inputs[i].1
        for y in 0..<lineHeight {
          let at = (row * lineHeight + y) * width
          x.replaceSubrange(at..<(at + w), with: pixels[(y * w)..<((y + 1) * w)])
        }
      }
      let widths = batch.map { Int64(inputs[$0].1) }
      let result = try session.run([
        "image": Tensor.floats(x, [batch.count, 1, lineHeight, width]), "widths": Tensor.longs(widths, [batch.count]),
      ])
      guard session.outputs.count >= 2, let logprobs = result[session.outputs[0]], let lengths = result[session.outputs[1]]?.longs(),
        logprobs.shape.count == 3, lengths.count == batch.count
      else { throw Failure("the reader gave no answer") }
      let frames = logprobs.shape[1]
      let classes = logprobs.shape[2]
      let values = logprobs.floats()
      for (row, i) in batch.enumerated() {
        let (raw, confidences) = Ctc.decode(values, row * frames * classes, min(frames, Int(lengths[row])), classes, alphabet)
        // the reader writes a private sign before a raised number, and ي for a last ye with two dots
        let visual = raw.replacingOccurrences(of: "\u{e0f1}", with: "").replacingOccurrences(of: "ي", with: "ی").trim()
        let sum = confidences.reduce(0.0) { $0 + Double($1) }
        let confidence = confidences.isEmpty ? Float(0) : Float(sum / Double(confidences.count))
        results[i] = Recognition(text: Bidi.logicalFromVisual(visual).trim(), visual: visual, confidence: confidence)
      }
    }
    return results
  }

  /// Indices grouped by similar width, each group at most BATCH_PIXELS wide in total.
  private func batches(_ widths: [Int]) -> [[Int]] {
    let order = widths.indices.sortedBy { widths[$0] }
    var out: [[Int]] = []
    var start = 0
    while start < order.count {
      var end = start + 1
      while end < order.count && (end - start + 1) * widths[order[end]] <= KetabOcr.BATCH_PIXELS { end += 1 }
      out.append(Array(order[start..<end]))
      start = end
    }
    return out
  }

  private func roundUp(_ n: Int, _ multiple: Int) -> Int { (n + multiple - 1) / multiple * multiple }
}
