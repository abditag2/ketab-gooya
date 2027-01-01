package app.ketabgooya.book

import io.github.saeidh.ketab.core.book.Line
import io.github.saeidh.ketab.core.book.Page
import io.github.saeidh.ketab.core.book.Role
import io.github.saeidh.ketab.core.book.median
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Finds what a listener should not hear: running headers and footers, page numbers, stamps, advertisements, footnotes.
 *
 * Three tiny neural networks (18,000 numbers in all; cleaner/ has their making) look at each line of a page together
 * with the lines around it, and their mean decides. They see no picture, only facts about the lines: where they
 * stand, the gaps between them, whether they lie under the printed footnote line, start with a number the text above
 * refers to, or stand on the neighbouring pages too.
 */
object Cleaner {
  private const val F = 32  // facts about a line
  private const val C = 24
  private const val NETS = 3
  private const val NEAR = 6  // pages to look at on each side

  /** Sets the role of every line that is not the book's text, and gives back lines the page rules took by mistake. */
  fun mark(pages: List<Page>) {
    for ((p, x) in pages.zip(facts(pages))) {
      val lines = sorted(p)
      for ((l, kind) in lines.zip(decide(net(x)).toList())) when (kind) {
        TEXT -> if (l.role == Role.HEADER || l.role == Role.PAGE_NUMBER || l.role == Role.FOOTNOTE) l.role = Role.BODY
        MARGIN -> l.role = Role.HEADER
        NOTE -> l.role = Role.FOOTNOTE
      }
    }
    runningHeads(pages)
    for (p in pages) {
      val lines = sorted(p)
      smallPrint(lines)
      dropNoteNumbers(lines)
    }
  }

  /**
   * Notes the networks miss because they fill half a page: where the text has raised numbers, the notes begin at the line in smaller print that starts with the first of them,
   * and no line from there on has such a number.
   */
  private fun smallPrint(lines: List<Line>) {
    val from = lines.indexOfLast { it.raised != null } + 1
    val first = lines.take(from).firstNotNullOfOrNull { l -> raised(l).firstOrNull() } ?: return
    val start = (from until lines.size).firstOrNull { k -> lead(FLIPPED.replace(lines[k].text.trim(), "$3$2 $1")) == first } ?: return
    fun size(ls: List<Line>) = median(ls.map { (it.box[3] - it.box[1]).toDouble() })
    if (size(lines.drop(start)) < 0.9 * size(lines.take(from).filter { it.raised != null })) for (l in lines.drop(start)) if (l.role == Role.BODY) l.role = Role.FOOTNOTE
  }

  private fun raised(l: Line): List<Int> =
    l.raised?.let { s -> SMALL.findAll(s).map { m -> m.value.map { DIGITS.indexOf(it) }.joinToString("").toInt() }.toList() }.orEmpty()

  /**
   * Headers the networks miss, mostly where a site's stamp stands above them: the first line under the stamp is one if a
   * bare page number stands beside it, if it begins or ends with a number that counts on with those of other pages, or
   * if the same words stand at the same height on a page nearby.
   */
  private fun runningHeads(pages: List<Page>) {
    val heads = pages.map { p -> sorted(p).filter { it.box[3] < 0.1 * p.height && !ADDRESS.containsMatchIn(it.text) && it.text.any(Char::isLetterOrDigit) } }
    fun edges(l: Line) = EDGE.findAll(latin(l.text.trim())).map { it.value.toInt() }.toList()
    for ((i, all) in heads.withIndex()) {
      val first = all.firstOrNull() ?: continue
      val middle = (first.box[1] + first.box[3]) / 2.0
      val row = all.filter { abs((it.box[1] + it.box[3]) / 2.0 - middle) < 0.6 * (first.box[3] - first.box[1]) }
      fun level(o: Line, j: Int, l: Line) = abs(o.box[1].toDouble() / pages[j].height - l.box[1].toDouble() / pages[i].height) < 0.01
      val again = row.any { l ->
        val words = key(l.text)
        words.length > 4 && (i - NEAR..i + NEAR).any { j -> j != i && j in pages.indices && heads[j].any { level(it, j, l) && alike(words, key(it.text)) } }
      }
      val beside = row.size > 1 && row.any { it.role == Role.HEADER && key(it.text).isEmpty() }
      val counts = row.any { l ->
        edges(l).any { n ->
          pages.indices.any { j -> j != i && abs(j - i) <= 2 * NEAR && heads[j].any { o -> level(o, j, l) && edges(o).any { it - n == j - i } } }
        }
      }
      if (beside || counts || again) row.forEach { it.role = Role.HEADER }
    }
  }

  private val EDGE = Regex("^[0-9]{1,4}(?![0-9])|(?<![0-9])[0-9]{1,4}$")

  private const val TEXT = 0
  private const val MARGIN = 1
  private const val NOTE = 2

  /** The likeliest reading of a page in which no text follows a footnote. */
  fun decide(chances: Array<FloatArray>): IntArray {
    val log = chances.map { c -> DoubleArray(3) { ln(max(c[it], 1e-6f).toDouble()) } }
    var score = log.sumOf { max(it[NOTE], it[MARGIN]) }
    var best = score
    var split = 0  // the first line that can be a footnote
    for ((k, l) in log.withIndex()) {
      score += max(l[TEXT], l[MARGIN]) - max(l[NOTE], l[MARGIN])
      if (score > best) {
        best = score
        split = k + 1
      }
    }
    return IntArray(log.size) { k -> if (log[k][MARGIN] > log[k][if (k < split) TEXT else NOTE]) MARGIN else if (k < split) TEXT else NOTE }
  }

  /** The small numbers in the text that point to this page's notes, and [12] for notes at the book's end. */
  private fun dropNoteNumbers(lines: List<Line>) {
    val notes = lines.filter { it.role == Role.FOOTNOTE }.flatMap { l ->
      listOfNotNull(lead(l.text.trim()), TRAIL.find(l.text.trim())?.value?.let(::number))
    }.toSet() + lines.flatMap(::raised).let { if (it.isEmpty()) it else it.min()..it.max() }  // one that the reader took for a number of the text stands among them
    for (l in lines) {
      if (l.role == Role.FOOTNOTE || l.role == Role.HEADER) continue
      val print = l.raised?.let { s -> RAISED.replace(s) { m -> if (s.getOrNull(m.range.last + 1)?.isLetter() == true) " " else "" } } ?: l.text
      val text = POINTER.replace(print) { m ->
        val stuck = m.groupValues[2]
        if (m.groupValues[1].isNotEmpty() || number(stuck.ifEmpty { m.groupValues[3] }) in notes) (if (print.getOrNull(m.range.last + 1)?.isLetter() == true) " " else "") else m.value
      }
      if (text != l.text) l.check(text)
    }
  }

  private const val DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹"
  private val SMALL = Regex("[$DIGITS]{1,3}")
  private val RAISED = "[$DIGITS]+".let { Regex("\\s?(\\($it\\)|\\[$it]|$it)") }
  private val FLIPPED = Regex("^([A-Za-z]{1,3}) ?([-–—]+) ?([0-9۰-۹٠-٩]{1,3})(?= |$)")  // `۱- c`: before an English letter the number comes out behind it
  private val TRAIL = Regex("(?<![0-9۰-۹٠-٩])[0-9۰-۹٠-٩]{1,2}$")
  private val POINTER = Regex("\\s?(\\[[0-9۰-۹٠-٩]{1,3}])|(?<=[\\p{L}»\"”])([0-9۰-۹٠-٩]{1,2})(?![0-9۰-۹٠-٩])|\\s?\\(([0-9۰-۹٠-٩]{1,2})\\)")

  // ------------------------------------------------------------------------------------------------ the facts

  private class Spot(val y: Double, val key: String, val numbers: List<Int>)

  fun sorted(p: Page): List<Line> = p.lines.sortedBy { it.box[1] + it.box[3] }

  /** For each page, for each line from top to bottom: its facts. Must be the same as feats() in cleaner/facts.py. */
  fun facts(pages: List<Page>): List<Array<FloatArray>> {
    val lines = pages.map(::sorted)
    val spots = pages.zip(lines).map { (p, ls) ->
      ls.map { Spot((it.box[1] + it.box[3]) / 2.0 / p.height, key(it.text), numbers(it.text)) }
    }
    return pages.indices.map { i -> facts(i, pages, lines[i], spots) }
  }

  private fun facts(i: Int, pages: List<Page>, ls: List<Line>, spots: List<List<Spot>>): Array<FloatArray> {
    val p = pages[i]
    if (ls.isEmpty()) return emptyArray()
    val w = p.width.toDouble()
    val h = p.height.toDouble()
    val flat = ls.filter { it.box[2] - it.box[0] > 3 * (it.box[3] - it.box[1]) }.ifEmpty { ls }
    val mh = median(flat.map { (it.box[3] - it.box[1]).toDouble() })
    val x0 = flat.minOf { it.box[0] }
    val x1 = flat.maxOf { it.box[2] }
    val tw = max(1, x1 - x0).toDouble()
    val cy = ls.map { (it.box[1] + it.box[3]) / 2.0 }
    val steps = cy.zipWithNext { a, b -> b - a }.filter { it > 0.5 * mh }
    val pitch = if (steps.isEmpty()) 1.5 * mh else median(steps)
    val rule = p.rules.filter { r ->
      val y = r[2] * h
      val x = (r[0] + r[1]) / 2 * w
      cy.any { it < y } && cy.any { it > y } && ls.none { l -> l.box[0] < x && x < l.box[2] && l.box[1] + 0.2 * mh < y && y < l.box[3] - 0.2 * mh }
    }.maxOfOrNull { it[2] * h }
    val near = (max(0, i - NEAR)..min(pages.size - 1, i + NEAR)).filter { it != i }
    val nn = max(1, near.size)
    val notes = notes(ls.map { it.text.trim() })
    return Array(ls.size) { k ->
      val (a, b, c, e) = ls[k].box
      val t = ls[k].text.trim()
      val s = spots[i][k]
      val n = max(1, t.length).toDouble()
      val up = (k - 1 downTo 0).map { cy[k] - cy[it] }.firstOrNull { it > 0.5 * mh } ?: (4 * pitch)
      val down = (k + 1 until ls.size).map { cy[it] - cy[k] }.firstOrNull { it > 0.5 * mh } ?: (4 * pitch)
      var same = 0
      var counted = 0
      var slot = 0
      for (j in near) {
        val there = spots[j].filter { abs(it.y - s.y) < 0.02 }
        if (spots[j].any { abs(it.y - s.y) < 0.006 }) slot++
        if (s.key.length > 1 && !(s.y > 0.2 && s.y < 0.8) && there.any { it.key.length > 1 && alike(s.key, it.key) }) same++
        if (s.numbers.isNotEmpty() && there.any { o -> o.numbers.any { m -> s.numbers.any { m - it == j - i } } }) counted++
      }
      doubleArrayOf(
        s.y, max(0.0, (0.15 - s.y) / 0.15), max(0.0, (s.y - 0.85) / 0.15), (e - b) / mh - 1, (c - a) / tw,
        ((a + c) / 2.0 - (x0 + x1) / 2.0) / tw, (a - x0) / tw, (x1 - c) / tw,
        min(up / pitch, 4.0) - 1, min(down / pitch, 4.0) - 1, 1.0 / (k + 1), 1.0 / (ls.size - k), bit(k == 0), bit(k == ls.size - 1),
        bit(rule != null), bit(rule != null && cy[k] > rule), if (rule == null) 0.0 else ((cy[k] - rule) / h * 5).coerceIn(-1.0, 1.0),
        bit(MARK.find(t) != null), t.count(::isDigit) / n, t.count { it in 'a'..'z' || it in 'A'..'Z' } / n, t.count(::isPersian) / n,
        min(n, 80.0) / 80, bit(t.isNotEmpty() && t.last() in ".!؟?:»"), bit(ADDRESS.containsMatchIn(t)),
        min(same, 6) / 6.0, min(counted, 6) / 6.0, slot.toDouble() / nn, bit(s.key.isEmpty() && s.numbers.isNotEmpty()),
        bit(e - b > 2 * (c - a)), nn / 12.0, if (k >= notes.from) notes.counted else 0.0, if (k >= notes.from) notes.referred else 0.0,
      ).let { d -> FloatArray(F) { d[it].toFloat() } }
    }
  }

  class Notes(val from: Int, val counted: Double, val referred: Double)

  /** Where the page's notes begin if its last numbered lines count on (1, 2, 3), how well they do so, and how many of them the text above refers to. */
  fun notes(texts: List<String>): Notes {
    val leads = texts.mapIndexedNotNull { k, t -> lead(t)?.let { k to it } }
    val pointers = texts.map(::pointers)
    var best = Notes(texts.size, 0.0, 0.0)
    var top = -1
    var length = -1
    for (q in leads.indices) {
      val (from, first) = leads[q]
      var want = first
      for (j in q until leads.size) if (leads[j].second == want) want++
      val above = pointers.take(from).flatten().toSet()
      val referred = (first until want).count { it in above }
      val hits = want - first
      if (referred > top || referred == top && hits > length) {
        top = referred
        length = hits
        best = Notes(from, hits.toDouble() / (leads.size - q), referred.toDouble() / hits)
      }
    }
    return best
  }

  /** The number a line starts with, as a note or a list item does. */
  private fun lead(t: String): Int? {
    if (MARK.find(t) == null) return null
    val n = LEAD.find(t)?.groupValues?.get(1) ?: return null
    return if (n == "l") 1 else number(n)
  }

  /** Numbers that can refer to a note: in brackets, or small ones stuck to a word. */
  private fun pointers(t: String): List<Int> =
    (BRACKETED.findAll(t) + STUCK.findAll(t)).map { number(it.groupValues[1]) }.toList()

  private fun number(s: String) = latin(s).toInt()

  private fun latin(s: String) = String(CharArray(s.length) { if (isDigit(s[it])) '0' + Character.digit(s[it], 10) else s[it] })

  private val LEAD = Regex("^[\\s(\\[«]*([0-9۰-۹٠-٩]{1,3}|l)(?![0-9۰-۹٠-٩])")
  private val BRACKETED = Regex("[(\\[]([0-9۰-۹٠-٩]{1,3})[)\\]]")
  private val STUCK = Regex("(?<=\\p{L})[»\"”)]?[.،؛:]?([0-9۰-۹٠-٩]{1,2})(?![0-9۰-۹٠-٩])")
  private val MARK = Regex("^[\\s(\\[«]*([0-9۰-۹٠-٩]{1,3}|[*†]{1,3}|l)[\\s)\\]]*([.\\-ـ_–—:)]|\\s|$)|^[*†]")
  private val ADDRESS = Regex("@|t\\.me|https?:|www\\.|telegram|\\.com|\\.ir(?![\\p{L}\\p{N}_])|\\.org", RegexOption.IGNORE_CASE)
  private val NUMBER = Regex("[0-9]+")

  private fun bit(b: Boolean) = if (b) 1.0 else 0.0

  private fun isDigit(c: Char) = c in '0'..'9' || c in '۰'..'۹' || c in '٠'..'٩'

  private fun isPersian(c: Char) = c in 'ء'..'ي' || c in "پچژکگیۀ"

  private fun key(s: String) = s.filter(Char::isLetter).lowercase()

  private fun numbers(s: String): List<Int> {
    return NUMBER.findAll(latin(s)).map { it.value }.filter { it.length <= 4 }.map(String::toInt).toList()
  }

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

  // ---------------------------------------------------------------------------------------------- the network

  private val weights: FloatArray by lazy {
    val bytes = Cleaner::class.java.getResourceAsStream("/cleaner.bin")!!.use { it.readBytes() }
    FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
  }

  /** The chance of each line to be text, a header or the like, or a footnote. */
  fun net(x: Array<FloatArray>): Array<FloatArray> {
    val size = weights.size / NETS
    val votes = List(NETS) { net(x, it * size) }
    return Array(x.size) { k -> FloatArray(3) { q -> votes.sumOf { it[k][q].toDouble() }.toFloat() / NETS } }
  }

  private fun net(x: Array<FloatArray>, start: Int): Array<FloatArray> {
    var at = start
    fun dense(v: Array<FloatArray>, n: Int, m: Int): Array<FloatArray> {
      val w = at
      at += n * m + m
      return Array(v.size) { k -> FloatArray(m) { o -> var s = weights[w + n * m + o]; for (q in 0 until n) s += weights[w + o * n + q] * v[k][q]; s } }
    }
    var v = dense(x, F, C)
    for (r in v) for (q in r.indices) r[q] = max(0f, r[q])
    for (d in intArrayOf(1, 2, 4)) {  // each line with those 1, 2 and 4 lines away
      val w = at
      at += C * C * 3 + C
      v = Array(v.size) { k ->
        FloatArray(C) { o ->
          var s = weights[w + C * C * 3 + o]
          for (j in 0..2) {
            val r = v.getOrNull(k + (j - 1) * d) ?: continue
            for (q in 0 until C) s += weights[w + (o * C + q) * 3 + j] * r[q]
          }
          v[k][o] + max(0f, s)
        }
      }
    }
    v = dense(v, C, 3)
    for (r in v) {
      val e = r.map { exp(it - r.max()) }
      for (q in r.indices) r[q] = e[q] / e.sum()
    }
    return v
  }
}
