package app.ketabgooya.voice

/**
 * What the letters around a word settle, whatever the reader guessed: نه is nine in سی‌ونه, not "no"; تله is tele- in تله‌فیلم, not a trap; no ezafe stands before را or a verb;
 * and ال loses its l before the letters that Arabic calls those of the sun: عبدالرزاق is abdorrazzAq.
 */
object Certain {
  private val NINE = Regex("(?<!\\p{L})(?:بیست|سی|چهل|پنجاه|شصت|هفتاد|هشتاد|نود|صد)[ \u200c]?و[ \u200c]?(نه)(?=م|ساله|\\P{L}|$)")
  private val TELE = Regex("(?<!\\p{L})(تله)\u200c(?!(?:ها|های|هایی|هایش|ای|ی|ام|ات|اش|مان|تان|شان|موش|گذار|گذاری|انفجاری)(?!\\p{L}))")

  /** Puts the right signs (see [Reader]) at those places of [text]. */
  fun mend(text: String, signs: IntArray) {
    for (m in NINE.findAll(text)) {
      val n = m.groups[1]!!.range.first
      signs[n] = 13
      signs[n + 1] = if (text.getOrNull(n + 2) == 'م') 13 else 8
    }
    for (m in TELE.findAll(text)) signs[m.range.first] = 11
    var from = 0
    while (from < text.length) {
      val to = text.indexOf(' ', from).let { if (it < 0) text.length else it }
      val at = (from until to).filter { WordLists.isLetter(text[it]) }
      article(text, at, signs)
      if (at.size > 1 && at.last() == to - 1 && !text.startsWith("ه\u200cی", to - 3) && ALONE.matchesAt(text, minOf(to + 1, text.length))) free(text[to - 1], at[at.size - 2], to - 1, signs)
      from = to + 1
    }
  }

  private val ALONE = Regex("(?:(?:را|که|و|است|نیست|ن?بود(?:م|ی|ند)?|شد(?:م|ی|ند)?|گفت(?:م|ند)?|داشت(?:م|ند)?|گرفت(?:م|ند)?)(?![\\p{L}\u200c])|ن?می\u200c\\p{L})")
  private const val SUN = "تثدذرزسشصضطظلن"

  /** Takes the ezafe from a last letter. */
  private fun free(letter: Char, before: Int, last: Int, signs: IntArray) {
    val sign = signs[last]
    signs[last] = if (sign == 3 && letter != 'ه') 0 else Readings.bare(letter, sign)
    if (letter in "یي" && sign == 11 && signs[before] % 8 == 4) {  // xiy-e: its i stands with the letter before
      signs[before] -= 4
      signs[last] = 4
    }
  }

  private fun article(text: String, at: List<Int>, signs: IntArray) {
    for (k in 0 until at.size - 2) {
      val (alef, l, sun) = at.subList(k, k + 3)
      if (text[alef] != 'ا' || text[l] != 'ل' || text[sun] !in SUN || signs[l] != 8 || signs[sun] / 8 != 1) continue
      val short = if (k == 0) signs[alef] == 5 else text[at[k - 1]] != 'ا' && (signs[alef] in 2..6 || signs[alef] == 0 && signs[at[k - 1]] % 8 in 2..6)
      if (!short) continue
      signs[l] = 0
      signs[sun] += 8
    }
  }
}
