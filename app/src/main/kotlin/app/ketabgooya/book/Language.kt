package app.ketabgooya.book

/** The voice reads Persian only: is a text Persian? */
object Language {
  /** Little words that Persian cannot do without and that Arabic, Urdu and Kurdish write otherwise or hardly use. */
  private val LITTLE = setOf(
    "به", "از", "که", "را", "رو", "این", "است", "آن", "اون", "بود", "برای", "می", "نمی", "یک", "یه", "شد", "کرد", "چه", "هر", "اگر", "اگه", "نیست", "هست", "شده", "های",
  )
  private val WORD = Regex("[\\p{L}\\p{M}]+")

  /** Null when the text is too short to tell. */
  fun isPersian(text: String): Boolean? {
    val letters = text.count(Char::isLetter)
    if (letters < 40) return null
    if (text.count { it in '\u0600'..'\u06FF' && it.isLetter() } < letters / 2) return false
    val words = WORD.findAll(text).map { w -> w.value.filter(Char::isLetter).replace('ي', 'ی').replace('ك', 'ک') }.toList()
    return if (words.size < 60) null else words.count(LITTLE::contains) >= 0.03 * words.size
  }
}
