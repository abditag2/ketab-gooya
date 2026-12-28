// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/ocr.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

enum Ctc {
  /// Greedy CTC decoding (class 0 is the blank) of `frames` x `classes` log-probabilities starting at `offset` in
  /// `logprobs` -> the left-to-right string and each letter's peak probability.
  static func decode(_ logprobs: [Float], _ offset: Int, _ frames: Int, _ classes: Int, _ alphabet: [String]) -> (String, [Float]) {
    var chars = ""
    var confidences: [Float] = []
    var previous = 0
    for t in until(0, frames) {
      let row = offset + t * classes
      var best = 0
      for c in until(1, classes) where logprobs[row + c] > logprobs[row + best] { best = c }  // first maximum, as argmax
      let p = exp(logprobs[row + best])
      if best != 0 && best != previous {
        chars += best - 1 < alphabet.count ? alphabet[best - 1] : ""
        confidences.append(p)
      } else if best != 0 && !confidences.isEmpty {
        confidences[confidences.count - 1] = max(confidences[confidences.count - 1], p)
      }
      previous = best
    }
    return (chars, confidences)
  }
}
