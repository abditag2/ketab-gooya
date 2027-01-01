// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/ocr.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin. See NOTICE in the repository root.
package io.github.saeidh.ketab.core

import kotlin.math.exp

object Ctc {
  private const val DASHES = "-–—_"
  private const val FAINT_DASH = 0.2  // in place of nothing. Of 36 long dashes on nine pages of a novel the model alone wrote 23, with this all 36 and no wrong one

  /**
   * Greedy CTC decoding (class 0 is the blank) of [frames] x [classes] log-probabilities starting at [offset] in
   * [logprobs] -> the left-to-right string and each letter's peak probability.
   *
   * A long dash between two words is seen, but the model often likes "nothing" better. There a smaller chance is enough, except before the first letter of a Persian line (the last one here), where specks stand.
   */
  fun decode(
    logprobs: FloatArray, offset: Int, frames: Int, classes: Int, alphabet: List<String>,
  ): Pair<String, List<Float>> {
    val chars = StringBuilder()
    val confidences = mutableListOf<Float>()
    val dashes = alphabet.indices.filter { alphabet[it] in DASHES }.map { it + 1 }
    val long = alphabet.indexOf("–") + 1
    var faint = 0  // dashes of a small chance since the last letter
    var previous = 0
    for (t in 0 until frames) {
      val row = offset + t * classes
      var best = 0
      for (c in 1 until classes) if (logprobs[row + c] > logprobs[row + best]) best = c  // first maximum, as argmax
      var p = exp(logprobs[row + best])
      var weak = false
      if (best == 0 && long != 0) {
        val chance = dashes.sumOf { exp(logprobs[row + it].toDouble()) }.toFloat()
        if (chance > FAINT_DASH) {
          best = long
          p = chance
          weak = true
        }
      }
      if (best != 0 && best != previous) {
        chars.append(alphabet[best - 1])
        confidences.add(p)
        faint = if (weak) faint + 1 else 0
      } else if (best != 0) {
        confidences[confidences.size - 1] = maxOf(confidences.last(), p)
      }
      previous = best
    }
    chars.setLength(chars.length - faint)
    return chars.toString() to confidences.dropLast(faint)
  }
}
