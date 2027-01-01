package app.ketabgooya.voice

/** What the letters around a word settle, whatever the reader guessed: نه is nine in سی‌ونه, not "no"; تله is tele- in تله‌فیلم, not a trap. */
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
  }
}
