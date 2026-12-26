package app.ketabgooya.book

import io.github.saeidh.ketab.core.book.Page
import io.github.saeidh.ketab.core.book.Role
import kotlin.math.abs

/**
 * Running headers, footers and advertisements: text that stands in the same place at the top or bottom of several
 * pages. A header in two halves (book on one side, author on the other) looks like a couplet to the page reader.
 */
object Margins {
  private const val PAGES = 3
  private const val EDGE = 0.13

  private class Spot(val page: Int, val key: String, val y: Double, val mark: () -> Unit)

  fun mark(pages: List<Page>) {
    // a foreign name at the foot of the page, alone on its line, is a footnote's
    for (p in pages) for (l in p.lines) if (l.role != Role.FOOTNOTE && l.box[1] > 0.6 * p.height && isForeignNote(l.text)) l.role = Role.FOOTNOTE
    val spots = pages.flatMapIndexed { i, p ->
      p.lines.mapNotNull { l ->
        val y = (l.box[1] + l.box[3]) / 2.0 / p.height
        val key = l.text.filter(Char::isLetter).lowercase()
        if (key.length < 2 || y in EDGE..1 - EDGE) null else Spot(i, key, y) { l.role = Role.HEADER }
      }
    }
    for (s in spots) {
      val same = spots.filter { abs(it.y - s.y) < 0.02 && alike(it.key, s.key) }.map { it.page }.toSet()
      if (same.size >= PAGES) s.mark()
    }
  }

  fun isForeignNote(s: String) = s.length < 70 && s.count { it in 'a'..'z' || it in 'A'..'Z' } >= 3 && s.none { it in 'آ'..'ی' }

  /** The same text, but for a few letters the reader got wrong. */
  fun alike(a: String, b: String): Boolean {
    if (a == b) return true
    val limit = maxOf(a.length, b.length) / 4
    if (abs(a.length - b.length) > limit) return false
    var row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      val next = IntArray(b.length + 1)
      next[0] = i
      for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
      row = next
    }
    return row[b.length] <= limit
  }
}
