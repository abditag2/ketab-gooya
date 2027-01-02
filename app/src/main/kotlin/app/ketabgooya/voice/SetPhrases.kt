package app.ketabgooya.voice

/**
 * Arabic that Persian books quote word for word (علی‌ای‌حال, دام ظله, بسم الله), the titles of the old court and the months of the moon. How they are said is known, and the reader, which met
 * few of them, guesses wrong. `phrases.tsv` (ketab-voice, `phrasetable.py`) has for each: what is printed, without its gaps; how it is said, in Persian letters, the silent ones gone (عل‌لحساب);
 * and a sign for each of these letters (see [Reader]). A ~ after what is printed: not before an ending or را, for there من جمله is two ordinary words.
 */
object SetPhrases {
  class Said(val text: String, val signs: List<Int>)

  private val table: Map<String, Said> by lazy {
    SetPhrases::class.java.getResourceAsStream("/phrases.tsv")!!.bufferedReader().useLines { lines ->
      lines.map { it.split('\t') }.associate { (printed, said, signs) -> printed to Said(said, signs.map { it - 'a' }) }
    }
  }
  private val longest by lazy { table.keys.maxOf { it.length } }

  /** Every phrase in [text]: its first and last character, and how it is said. The longest wins: رحمه الله علیه is not رحمه الله. */
  fun find(text: String): List<Pair<IntRange, Said>> {
    val out = mutableListOf<Pair<IntRange, Said>>()
    var i = 0
    while (i < text.length) {
      var end = i
      if (WordLists.isLetter(text[i]) && (i == 0 || !inWord(text[i - 1]))) {
        val key = StringBuilder()
        var j = i
        while (j < text.length && key.length < longest && (inWord(text[j]) || text[j] in GAPS)) {
          if (WordLists.isLetter(text[j])) same(text[j])?.let(key::append)
          j++
          if (inWord(text[j - 1]) && (j == text.length || !inWord(text[j]))) (table[key.toString()] ?: if (GOES_ON.matchesAt(text, j)) null else table["$key~"])?.let {
            if (end > i) out.removeAt(out.lastIndex)
            out += i until j to it
            end = j
          }
        }
      }
      i = maxOf(end, i + 1)
    }
    return out
  }

  /** رئیس, رییس and شاء, شا are one. */
  private fun same(c: Char): Char? = when (c) { 'أ' -> 'ا'; 'ؤ' -> 'و'; 'ئ' -> 'ی'; 'ء' -> null; else -> c }

  private fun inWord(c: Char) = WordLists.isLetter(c) || c in SIGNS

  private val GOES_ON = Regex("\u200c| را(?![\\p{L}\u200c])")
  private const val GAPS = " \u200c"
  private val SIGNS = '\u064b'..'\u0652'
}
