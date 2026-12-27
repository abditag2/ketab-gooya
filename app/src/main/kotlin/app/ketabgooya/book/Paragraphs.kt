package app.ketabgooya.book

import io.github.saeidh.ketab.core.book.Line
import io.github.saeidh.ketab.core.book.Page
import io.github.saeidh.ketab.core.book.Role
import io.github.saeidh.ketab.core.book.median
import kotlin.math.abs

/**
 * Mends where paragraphs start. The page rules judge each page alone, so they cannot tell whether its first line goes
 * on from the page before; the end of that page can. They also miss headings that fill most of a line.
 */
object Paragraphs {
  /** To be called when headers and notes are marked. */
  fun mend(pages: List<Page>) {
    talk(pages)
    var before: Page? = null
    for (p in pages) {
      partHeadings(text(p).filter { it.role == Role.BODY })
      val first = text(p).firstOrNull() ?: continue  // a page of pictures does not end a sentence
      val last = before?.let { text(it).last() }
      if (last != null && first.role == Role.BODY && last.role == Role.BODY) {
        val ended = ends(last.text)
        val gap = gap(last, text(before) + text(p))  // both pages: a motto alone on its page is not a full line
        if (!ended && gap < 0.08) first.start = false
        else if (gap >= 0.08 && (ended || text(before).size < 5) || gap > 0.4) first.start = true  // a line that stops half way ends a paragraph, full stop or not, and so does a motto
      }
      before = p
    }
  }

  /** Novels from the web give each speaker a sign: `_سلام`, `+سلام`, `*سلام`. Where that is the custom, such a line starts a paragraph. */
  private fun talk(pages: List<Page>) {
    val said = pages.flatMap(::text).filter { it.role == Role.BODY && SPEAKER.containsMatchIn(it.text) }
    for ((_, l) in said.groupBy { it.text.trimStart().first() }) if (l.size >= 3) l.forEach { it.start = true }
  }

  private val SPEAKER = Regex("^\\s*[_+*×]\\s?[\\u0621-\\u06CC«\"]")

  /** On a justified page, a line with extra space above that stops early, and not at a sentence's end, is a heading. */
  private fun partHeadings(l: List<Line>) {
    if (l.size < 8) return
    val height = median(l.map { (it.box[3] - it.box[1]).toDouble() })
    val left = left(l)
    val y = l.map { (it.box[1] + it.box[3]) / 2.0 }
    val pitch = median(y.zipWithNext { a, b -> b - a }.filter { it > height / 2 }.ifEmpty { return })
    if (l.count { abs(it.box[0] - left) < height / 2 } < 0.6 * l.size) return
    for (i in 1 until l.size - 1) {
      if (y[i] - y[i - 1] > 1.35 * pitch && l[i].box[0] - left > 1.2 * height && l[i + 1].box[0] - left < height && !ends(l[i].text) && l[i].text.last() !in "،؛") {
        l[i].start = true
        l[i + 1].start = true
      }
    }
  }

  private fun left(l: List<Line>) = l.map { it.box[0] }.sorted()[l.size / 5]

  private fun text(p: Page) = p.inOrder().filter { it.role !in Role.OUT_OF_FLOW && it.role != Role.FOOTNOTE && it.role != Role.CAPTION && it.text.any(Char::isLetterOrDigit) }

  fun ends(s: String) = s.trimEnd { it.isWhitespace() || it in "»\"”)]' " || it.isDigit() }.lastOrNull()?.let { it in ".!؟?…:" } ?: true

  /** How far from the left edge of the text the line stops, as a share of the text's width. */
  private fun gap(l: Line, all: List<Line>): Double {
    val body = all.filter { it.role == Role.BODY }
    val left = left(body)
    val right = body.maxOf { it.box[2] }
    return (l.box[0] - left).toDouble() / maxOf(1, right - left)
  }
}
