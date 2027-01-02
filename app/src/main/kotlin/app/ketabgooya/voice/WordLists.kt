package app.ketabgooya.voice

import java.io.File
import kotlin.math.ln
import kotlin.math.max

/**
 * How rare words are said: a dictionary, Wiktionary, and names and words that somebody has read (ketab-voice, `lists_export.py`).
 * No model learns 100,000 rare words by heart, so [Reader] looks them up. It still chooses among the forms that exist, and decides the ezafe.
 *
 * A line of the file is `word TAB times TAB forms TAB seen`, sorted by its bytes: how often the reader's lessons have the word, and its forms with one letter for
 * each sign, `a` for 0. Words with 30 lessons and more have a fourth part: the other forms that the lessons have of them, `-` if there are none.
 * The first line (`#`) has the number of all words in the lessons.
 */
class WordLists(file: File) {
  private val bytes = file.readBytes()

  /** The signs of [word] (letters only, see [letters]), better than the reader's own [signs] if the lists know better. [odds]: for each letter the logarithms of all signs. */
  fun better(word: String, signs: IntArray, odds: (letter: Int, sign: Int) -> Float): IntArray {
    val chosen = looked(word, signs, odds)
    val seen = find(word)?.seen?.takeIf { it.isNotEmpty() && word.length > 1 } ?: return chosen
    // Of a word that it has read thirty times the reader may say what it has read only: never midAnd for midAnad.
    val forms = fitted(seen, word, chosen, last = true)
    val plain = chosen.copyOf().also { if (word.last() == 'ی' && it.last() % 8 in EZAFES && it[it.size - 2] % 8 == I) it[it.size - 2] -= I }  // the i of xubi-ye may stand before the ye
    return if (forms.any { it.contentEquals(chosen) || it.contentEquals(plain) }) chosen else forms.maxBy { form -> form.indices.sumOf { odds(it, form[it]).toDouble() } }
  }

  private fun looked(word: String, signs: IntArray, odds: (letter: Int, sign: Int) -> Float): IntArray {
    val times = times(word)
    if (times >= WELL_KNOWN || word.length < 2 || word.startsWith("می") || word.startsWith("نمی")) return signs  // the reader knows its verbs
    val options = options(word, signs)
    if (options.isEmpty() || options.any { it.contentEquals(signs) }) return signs
    fun sure(form: IntArray) = form.indices.sumOf { odds(it, form[it]).toDouble() }
    val best = options.maxBy(::sure)
    return if (times < HARDLY_KNOWN || sure(signs) - sure(best) <= POSSIBLE) best else signs
  }

  /** How often the reader's lessons have [word]. */
  fun times(word: String) = find(word)?.times ?: 0

  /** Is [word] in the lessons or the lists, as it is or with an ending? */
  fun knows(word: String) = times(word) > 0 || options(word, IntArray(word.length) { 8 }).isNotEmpty()

  private val total = ln((find("#")?.times ?: 1).toDouble())

  /** [text] with a space or half space where words have lost it (پنجاهونهم): only in a word that nobody knows, and only between words that the reader knows well. Those in [whole] stay. */
  fun apart(text: String, whole: Set<String> = emptySet()): String = text.split(' ').joinToString(" ") { written ->
    val word = String(written.filter(::isLetter).map(::fold).toCharArray())
    val parts = if (word.length < 5 || word in whole || HALF in written || knows(word)) emptyList() else number(word).ifEmpty { beforeK(word) }.ifEmpty { if (word.length < 6) emptyList() else parts(word) }
    val cuts = HashMap<Int, String>()
    var at = 0
    for ((a, b) in parts.zipWithNext()) {
      at += a.length
      cuts[at] = if (a == "و" || b == "و" || a in PREPOSITIONS || b[0] in "کگ" && a.last() in OPEN) " " else HALF
    }
    at = 0
    buildString {
      for (c in written) {
        if (isLetter(c)) cuts[at++]?.let(::append)
        append(c)
      }
    }
  }

  /** The parts of a number in one piece (سیونهم), or none. */
  private fun number(word: String) = NUMBER.matchEntire(word)?.groupValues?.let { (_, tens, more, last) -> listOf(tens) + (if (more.isEmpty()) emptyList() else listOf("و", more)) + "و" + last }.orEmpty()

  /** Two words that have lost the space between them because the long stroke of ک or گ hangs over the letter before: ناظرکبیر, میزکوچکی. */
  private fun beforeK(word: String): List<String> =
    (2..word.length - 3).filter { word[it] in "کگ" && word[it - 1] in OPEN }.map { listOf(word.take(it), word.drop(it)) }.firstOrNull { p -> p.all { times(it) >= HUNG } }.orEmpty()

  /** The likeliest parts of a joined [word], at most four, or none. */
  private fun parts(word: String): List<String> {
    val known = HashMap<String, Double?>()
    fun worth(part: String) = known.getOrPut(part) {
      val times = times(part)
      if (if (part in SMALL) part !in ENDS && times < PART else part.length < 3 || times < PART) null
      else ln(max(times, 20).toDouble()) - total - if (part.length > 2) 0 else 2
    }
    val done = HashMap<Pair<Int, Int>, Pair<Double, List<String>>?>()
    fun best(from: Int, left: Int): Pair<Double, List<String>>? {
      if (from == word.length) return 0.0 to emptyList()
      if (left == 0) return null
      return done.getOrPut(from to left) {
        var out: Pair<Double, List<String>>? = null
        for (to in from + 1..word.length) {
          val part = word.substring(from, to)
          val worth = worth(part) ?: continue
          if (from == 0 && part in ENDS || part == "و" && to == word.length || part == "ی" && (to < word.length || word[from - 1] != 'ه')) continue  // a last و is the -o of ناهارو
          val rest = best(to, left - 1) ?: continue
          val sum = rest.first + worth
          if (out == null || sum > out.first) out = sum to listOf(part) + rest.second
        }
        out
      }
    }
    return best(0, 4)?.second?.takeIf { p -> p.size > 1 && p.any { it.length > 2 && it !in SMALL } }.orEmpty()
  }

  /** Every form of [word] that the lists allow: the word itself, or a word they know with an ending or a beginning. */
  fun options(word: String, signs: IntArray): List<IntArray> {
    val whole = fitted(word, signs, last = true)
    if (whole.isNotEmpty()) return whole
    val out = ArrayList<IntArray>()
    for (end in ENDINGS) {
      val k = word.length - end.length
      if (k > 1 && word.endsWith(end)) fitted(word.substring(0, k), signs.copyOf(k), last = false).mapTo(out) { it + signs.copyOfRange(k, signs.size) }
    }
    for (start in BEGINNINGS) {
      val k = start.length
      if (word.length - k > 1 && word.startsWith(start) && signs[k - 1] % 8 != 0) fitted(word.substring(k), signs.copyOfRange(k, signs.size), last = true).mapTo(out) { signs.copyOf(k) + it }
    }
    return out
  }

  /** The listed forms of [word] with the ending the reader gave it: its ezafe, or the vowel before an ending (ketAb-aS). */
  private fun fitted(word: String, signs: IntArray, last: Boolean) = fitted(find(word)?.forms.orEmpty(), word, signs, last)

  private fun fitted(forms: List<IntArray>, word: String, signs: IntArray, last: Boolean) = forms.map { form ->
    val end = signs.last() % 8
    val mine = form.last()
    if (if (last) end == EZAFE || end == YE else end != 0 && mine % 8 == 0)
      form[form.lastIndex] = if (last && word.last() in "یهوا") signs.last() else mine - mine % 8 + end
    form
  }

  /** [forms]: those that the lists allow. [seen]: all that the lessons have, if the word has enough of them. */
  private class Entry(val times: Int, val forms: List<IntArray>, val seen: List<IntArray>)

  private fun find(word: String): Entry? {
    val key = "$word\t".toByteArray()
    var low = 0
    var high = bytes.size
    while (low < high) {
      var start = (low + high) / 2
      while (start > low && bytes[start - 1] != NEW_LINE) start--
      var end = start
      while (bytes[end] != NEW_LINE) end++
      val order = key.indices.firstNotNullOfOrNull { i -> ((key[i].toInt() and 0xFF) - (bytes[start + i].toInt() and 0xFF)).takeIf { it != 0 } } ?: 0
      when {
        order < 0 -> high = start
        order > 0 -> low = end + 1
        else -> {
          val parts = String(bytes, start + key.size, end - start - key.size).split('\t')
          val (forms, more) = List(2) { parts.getOrElse(it + 1) { "" }.split(' ').filter { f -> f.isNotEmpty() && f != "-" }.map { f -> IntArray(f.length) { i -> f[i] - 'a' } } }
          return Entry(parts[0].toInt(), forms, if (parts.size > 2) forms + more else emptyList())
        }
      }
    }
    return null
  }

  companion object {
    private const val POSSIBLE = 4.0  // e^-4 of the reader's own reading
    private const val HARDLY_KNOWN = 5
    private const val WELL_KNOWN = 100
    private const val PART = 50
    private const val HUNG = 15
    private const val OPEN = "اآدذرزژو"  // letters that do not join the next one
    private const val HALF = "\u200c"
    private const val EZAFE = 3
    private const val YE = 7
    private val EZAFES = setOf(EZAFE, YE)
    private const val I = 4
    private const val NEW_LINE = '\n'.code.toByte()
    private val ENDINGS = "هایشان هایمان هایتان هایش هایم هایت هایی های ها شان مان تان ترین تر اش ام ات ای ش م ت ی".split(' ')
    private val SMALL = "ات از اش ام اند ای ایم بر به بی تا تر ته در ده را رو سر سی مو می نمی نه ها های هایی هم و پا که گه ی".split(' ').toSet()  // short words that can be a part
    private val ENDS = "ات اش ام اند ای ایم تر ها های هایی ی".split(' ').toSet()  // never the first part
    private val PREPOSITIONS = setOf("به", "از", "در", "بر", "تا")
    private val TENS = "بیست|سی|چهل|پنجاه|شصت|هفتاد|هشتاد|نود|صد|دویست|سیصد|چهارصد|پانصد|ششصد|هفتصد|هشتصد|نهصد|هزار"
    private val NUMBER = Regex("($TENS)(?:و($TENS))?و((?:یک|دو|سه|چهار|پنج|شش|شیش|هفت|هشت|نه|$TENS|سو|ده)(?:م|مین)?)")
    private val BEGINNINGS = listOf("نمی", "می", "ب", "ن")

    /** Is [c] a letter as the lists count them? */
    fun isLetter(c: Char) = c in '\u0621'..'\u06cc' && c !in '\u064b'..'\u065f' && c != '\u0670'
    fun fold(c: Char) = when (c) { 'ي' -> 'ی'; 'ك' -> 'ک'; 'ۀ' -> 'ه'; else -> c }
  }
}
