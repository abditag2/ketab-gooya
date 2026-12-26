package app.ketabgooya.book

import io.github.saeidh.ketab.core.book.Line
import io.github.saeidh.ketab.core.book.Page
import io.github.saeidh.ketab.core.book.Role

/**
 * Sentences and paragraphs that run over the end of a page. The page rules judge each page alone, so they cannot
 * tell whether its first line goes on from the page before; the end of that page can.
 */
object PageBreaks {
  /** To be called when headers and notes are marked. */
  fun mend(pages: List<Page>) {
    var before: Page? = null
    for (p in pages) {
      val first = text(p).firstOrNull() ?: continue  // a page of pictures does not end a sentence
      val last = before?.let { text(it).last() }
      if (last != null && first.role == Role.BODY && last.role == Role.BODY) {
        val ended = ends(last.text)
        val gap = gap(last, text(before))
        if (!ended && gap < 0.08) first.start = false
        else if (ended && gap >= 0.08 || gap > 0.4) first.start = true  // a line that stops half way ends a paragraph, full stop or not
      }
      before = p
    }
  }

  private fun text(p: Page) = p.inOrder().filter { it.role !in Role.OUT_OF_FLOW && it.role != Role.FOOTNOTE && it.role != Role.CAPTION && it.text.any(Char::isLetterOrDigit) }

  fun ends(s: String) = s.trimEnd { it.isWhitespace() || it in "»\"”)]' " || it.isDigit() }.lastOrNull()?.let { it in ".!؟?…:" } ?: true

  /** How far from the left edge of the text the line stops, as a share of the text's width. */
  private fun gap(l: Line, all: List<Line>): Double {
    val body = all.filter { it.role == Role.BODY }
    val left = body.map { it.box[0] }.sorted().let { it[it.size / 5] }
    val right = body.maxOf { it.box[2] }
    return (l.box[0] - left).toDouble() / maxOf(1, right - left)
  }
}
