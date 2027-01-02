package app.ketabgooya.voice

/** Writes how a word is said into the word itself, with the marks that Persian has for it: کتابِ, بَنّا, خانه‌یِ. The voice [BigVoice] was taught to say what they say (`marks.py`).
 * What such marks leave open is written as people write it, or the voice guesses wrong: حَتّا and not حَتّی, مَثَلاً and not مَثَلاَ, تَأکید and not تَاکید, بِلَخَره and not باِلاَخَره (tanvin was wrong in 29 of 100 words, now in 2). */
object Marks {
  private const val SHADDA = '\u0651'
  private const val KASRA = '\u0650'
  private const val TANVIN = '\u064b'  // people write it, and it stays
  private const val HALF_SPACE = '\u200c'
  private const val LONG_A = 1  // places in Reader.VOWELS
  private const val A = 2
  private const val O = 5
  private const val U = 6
  private val VOWEL = mapOf(A to '\u064e', 3 to KASRA, O to '\u064f')
  private val OWN_E = setOf("که", "به", "چه", "نه", "سه")
  private const val PRINTED = "\u064c\u064d\u064e\u064f\u0650\u0651\u0652\u0654\u0670"

  private class Letter(var c: Char, var times: Int, var vowel: Int) {
    var gone = false
    val short get() = vowel in VOWEL
  }

  /** [signs]: one of the reader's signs for each letter of [printed]. */
  fun write(printed: String, signs: List<Int>, ezafe: Boolean = true): String {
    val word = printed.filter { it !in PRINTED }
    val at = word.indices.filter { word[it] in Reader.SOUNDS }
    if (at.isEmpty() || at.size != signs.size) return word
    val name = at.map { word[it] }.joinToString("")
    val letters = at.mapIndexed { k, i -> Letter(word[i], signs[k] / 8, signs[k] % 8) }
    val last = letters.lastIndex
    if (name.startsWith("خوک") && letters[1].vowel == U) letters[0].vowel = O  // خُوک: nearly all other words in خو have an o or a khā, and the voice says "khok". Other words get worse with it.
    for (k in 1..last) handOver(letters, k, starts = word[at[k] - 1] == HALF_SPACE)
    val out = StringBuilder()
    for ((i, c) in word.withIndex()) {
      val k = at.indexOf(i)
      if (k < 0) out.append(c)
      if (k < 0 || letters[k].gone) continue
      val l = letters[k]
      val silentHe = c == 'ه' && l.times == 0
      val printedTanvin = word.getOrNull(i + 1) == TANVIN || c == 'ا' && word.getOrNull(i - 1) == TANVIN
      if (k == last && k > 1 && c == 'ا' && l.vowel == A && !printedTanvin) return out.append(c).append(TANVIN).append(word, i + 1, word.length).toString()
      val longA = c == 'ی' && l.times == 0 && l.vowel == LONG_A && (k == last || word.getOrNull(i + 1) == HALF_SPACE)  // حتی, موسی, علی‌رغم
      out.append(if (longA) 'ا' else if (!printedTanvin && word.getOrNull(i - 1) != HALF_SPACE && isStop(letters, k)) 'أ' else c)
      if (l.times == 2) out.append(SHADDA)
      if (k == last && (l.vowel == 7 || l.vowel == 3 && !silentHe && name !in OWN_E)) {
        if (ezafe) out.append(if (silentHe) "\u200cی$KASRA" else "$KASRA")
      } else if (!printedTanvin && !silentHe) VOWEL[l.vowel]?.let { out.append(it) }
    }
    return out.toString()
  }

  /** A silent alef or ayn has the vowel of the letter before it: that letter gets it (تَعادُل), and such an alef goes (بِلَخَره), save that of the article (فوُقُ‌العاده) and one that begins a part ([starts]) of the word. */
  private fun handOver(letters: List<Letter>, k: Int, starts: Boolean) {
    val before = letters[k - 1]
    val l = letters[k]
    if (l.c !in "اع" || l.times > 0 || !l.short || before.vowel != 0 || before.times == 0) return
    val article = l.c == 'ا' && l.vowel == O
    if (l.c == 'ا' && !article && (starts || k == letters.lastIndex && l.vowel == A)) return
    before.vowel = l.vowel
    l.vowel = 0
    val next = letters.getOrNull(k + 1)
    if (l.c == 'ا' && !article) l.gone = true
    else if (next?.c == 'ا' && next.times > 0) { l.times = 1; next.times = 0 }  // the stop is the ayn's, not the alef's
  }

  /** Whether an alef inside a word is a stop, as in تأکید and جرأت. */
  private fun isStop(letters: List<Letter>, k: Int): Boolean {
    val l = letters[k]
    val before = letters.getOrNull(k - 1) ?: return false
    if (l.c != 'ا' || l.times == 0 || before.gone) return false
    return if (l.short) before.c !in "اآ" && before.vowel != LONG_A else l.vowel == 0 && before.short && letters.getOrNull(k + 1).let { it != null && it.times > 0 }
  }
}
