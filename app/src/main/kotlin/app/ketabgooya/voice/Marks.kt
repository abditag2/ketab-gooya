package app.ketabgooya.voice

/** Writes how a word is said into the word itself, with the marks that Persian has for it: کتابِ, بَنّا, خانه‌یِ. The voice [BigVoice] was taught to say what they say (`marks.py`). */
object Marks {
  private const val SHADDA = '\u0651'
  private const val KASRA = '\u0650'
  private const val TANVIN = '\u064b'  // people write it, and it stays
  private val VOWEL = mapOf(2 to '\u064e', 3 to KASRA, 5 to '\u064f')  // places in Reader.VOWELS
  private val OWN_E = setOf("که", "به", "چه", "نه", "سه")
  private const val PRINTED = "\u064c\u064d\u064e\u064f\u0650\u0651\u0652\u0654\u0670"

  /** [signs]: one of the reader's signs for each letter of [printed]. */
  fun write(printed: String, signs: List<Int>, ezafe: Boolean = true): String {
    val word = printed.filter { it !in PRINTED }
    val letters = word.indices.filter { word[it] in Reader.SOUNDS }
    if (letters.isEmpty() || letters.size != signs.size) return word
    val name = letters.map { word[it] }.joinToString("")
    val out = StringBuilder()
    for ((i, c) in word.withIndex()) {
      out.append(c)
      val k = letters.indexOf(i)
      if (k < 0) continue
      val times = signs[k] / 8
      val vowel = signs[k] % 8
      val silentHe = c == 'ه' && times == 0
      val tanvin = word.getOrNull(i + 1) == TANVIN || c == 'ا' && word.getOrNull(i - 1) == TANVIN
      if (times == 2) out.append(SHADDA)
      if (k == letters.lastIndex && (vowel == 7 || vowel == 3 && !silentHe && name !in OWN_E)) {
        if (ezafe) out.append(if (silentHe) "\u200cی$KASRA" else "$KASRA")
      } else if (!tanvin && !silentHe) VOWEL[vowel]?.let { out.append(it) }
    }
    return out.toString()
  }
}
