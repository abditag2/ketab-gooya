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
    for (p in pages) for (l in p.lines) if (l.role == Role.BODY && l.text.isBlank()) l.role = Role.HEADER  // an ornament, which would end the paragraph around it
    talk(pages)
    var before: Page? = null
    for (p in pages) {
      val body = text(p).filter { it.role == Role.BODY }
      partHeadings(body)
      quotations(body)
      besidePictures(body)
      foreign(body)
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

  private val SAID = Regex("[.!؟?…]\\s?»\\s*$")  // someone finished talking

  /** In a quotation set in from both margins every line looks like the first of a paragraph. Only one after a short line is. */
  private fun quotations(l: List<Line>) {
    if (l.size < 3) return
    val height = median(l.map { (it.box[3] - it.box[1]).toDouble() })
    val right = l.maxOf { it.box[2] }
    var from = 0
    while (from < l.size) {
      var to = from + 1
      while (to < l.size && abs(l[to].box[2] - l[from].box[2]) < 0.4 * height) to++
      val block = l.subList(from, to)
      from = to
      if (right - block[0].box[2] < 0.6 * height) continue
      // a few lines, or paragraphs of a line or two: one that goes to the edge of the text and whose sentence is not over goes on in the next
      val edge = if (block.size == 2) left(l) else l.minOf { it.box[0] }
      for (i in 1 until block.size) if (abs(block[i - 1].box[0] - edge) < 0.6 * height && !ends(block[i - 1].text)) block[i].start = false
      if (block.size < 3) continue
      val left = block.minOf { it.box[0] }
      val full = block.map { it.box[0] - left < 0.6 * height }
      // paragraphs of one line, as in talk, stop anywhere; the lines of a quotation all go to its edge
      if (full.dropLast(1).count { it } < 0.6 * (block.size - 1)) continue
      for (i in 1 until block.size) block[i].start = !full[i - 1] || SAID.containsMatchIn(block[i - 1].text)
    }
  }

  /** Beside a picture every line stops far from the edge of the page, and all at the same place: there it is full, and the next one goes on, unless it is set in. */
  private fun besidePictures(l: List<Line>) {
    if (l.size < 5) return
    val height = median(l.map { (it.box[3] - it.box[1]).toDouble() })
    val left = left(l)
    val right = l.maxOf { it.box[2] }
    var from = 0
    while (from < l.size) {
      var to = from + 1
      while (to < l.size && abs(l[to].box[0] - l[from].box[0]) < 0.4 * height) to++
      val block = l.subList(from, to)
      if (block.size >= 4 && block[0].box[0] - left > 3 * height && right - block.maxOf { it.box[2] } < 0.6 * height) {
        for (i in from + 1..minOf(to, l.size - 1)) l[i].start = right - l[i].box[2] > 0.6 * height || SAID.containsMatchIn(l[i - 1].text)
      }
      from = to
    }
  }

  /** The lines of an English passage begin at the left and stop anywhere on the right, as the first line of a Persian paragraph does. One that begins with a small letter goes on from the line before. */
  private fun foreign(l: List<Line>) {
    fun latin(s: String) = s.any { it in 'a'..'z' } && s.none { it in '\u0620'..'\u06D3' }
    for ((a, b) in l.zipWithNext()) if (latin(a.text) && latin(b.text) && b.text.trimStart().first() in 'a'..'z' && !ends(a.text)) b.start = false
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
