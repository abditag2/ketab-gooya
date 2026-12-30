package app.ketabgooya.voice

import java.io.File

/**
 * How rare words are said: a dictionary, Wiktionary, and names and words that somebody has read (ketab-voice, `lists_export.py`).
 * No model learns 100,000 rare words by heart, so [Reader] looks them up. It still chooses among the forms that exist, and decides the ezafe.
 *
 * A line of the file is `word TAB level TAB forms`, sorted by its bytes; a form has one letter for each sign, `a` for 0.
 * Level 0: the reader's lessons hardly had the word, the list decides. 1: the list decides if the reader held its form for possible. 2: the reader decides.
 */
class WordLists(file: File) {
  private val bytes = file.readBytes()

  /** The signs of [word] (letters only, see [letters]), better than the reader's own [signs] if the lists know better. [odds]: for each letter the logarithms of all signs. */
  fun better(word: String, signs: IntArray, odds: (letter: Int, sign: Int) -> Float): IntArray {
    val level = find(word)?.first ?: 0
    if (level == 2 || word.length < 2 || word.startsWith("می") || word.startsWith("نمی")) return signs  // the reader knows its verbs
    val options = options(word, signs)
    if (options.isEmpty() || options.any { it.contentEquals(signs) }) return signs
    fun sure(form: IntArray) = form.indices.sumOf { odds(it, form[it]).toDouble() }
    val best = options.maxBy(::sure)
    return if (level == 0 || sure(signs) - sure(best) <= POSSIBLE) best else signs
  }

  /** Every form of [word] that the lists allow: the word itself, or a word they know with an ending or a beginning. */
  private fun options(word: String, signs: IntArray): List<IntArray> {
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
  private fun fitted(word: String, signs: IntArray, last: Boolean) = find(word)?.second.orEmpty().map { form ->
    val end = signs.last() % 8
    val mine = form.last()
    if (if (last) end == EZAFE || end == YE else end != 0 && mine % 8 == 0)
      form[form.lastIndex] = if (last && word.last() in "یهوا") signs.last() else mine - mine % 8 + end
    form
  }

  /** The level and the forms of [word]. */
  private fun find(word: String): Pair<Int, List<IntArray>>? {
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
          val (level, forms) = String(bytes, start + key.size, end - start - key.size).split('\t')
          return level.toInt() to forms.split(' ').filter { it.isNotEmpty() }.map { f -> IntArray(f.length) { f[it] - 'a' } }
        }
      }
    }
    return null
  }

  companion object {
    private const val POSSIBLE = 4.0  // e^-4 of the reader's own reading
    private const val EZAFE = 3
    private const val YE = 7
    private const val NEW_LINE = '\n'.code.toByte()
    private val ENDINGS = "هایشان هایمان هایتان هایش هایم هایت هایی های ها شان مان تان ترین تر اش ام ات ای ش م ت ی".split(' ')
    private val BEGINNINGS = listOf("نمی", "می", "ب", "ن")

    /** Is [c] a letter as the lists count them? */
    fun isLetter(c: Char) = c in '\u0621'..'\u06cc' && c !in '\u064b'..'\u065f' && c != '\u0670'
    fun fold(c: Char) = when (c) { 'ي' -> 'ی'; 'ك' -> 'ک'; 'ۀ' -> 'ه'; else -> c }
  }
}
