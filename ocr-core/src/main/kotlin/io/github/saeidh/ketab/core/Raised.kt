// SPDX-License-Identifier: Apache-2.0
package io.github.saeidh.ketab.core

/** What the reader writes beside the letters of the book: a private sign to the left of every raised number (n, (n) or [n]), the number of a note. */
internal object Raised {
  const val SIGN = '\ue0f1'
  private const val DIGITS = "0123456789۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩"
  private const val SMALL = "⁰¹²³⁴⁵⁶⁷⁸⁹"
  private val NUMBER = Regex("$SIGN+([(\\[]?)([$DIGITS]*)")

  /** The print's letters alone. The reader writes ي for a last ye with two dots, which is the same letter. */
  fun plain(visual: String) = visual.replace(SIGN.toString(), "").replace('ي', 'ی')

  /** The same with raised numbers in small digits. */
  fun small(visual: String) = plain(NUMBER.replace(visual) { m -> m.groupValues[1] + m.groupValues[2].map { SMALL[DIGITS.indexOf(it) % 10] }.joinToString("") })
}
