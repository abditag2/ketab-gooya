package app.ketabgooya.book

/** The voice reads Persian only: is a text Persian? */
object Language {
  /** Little words that Persian cannot do without and that Arabic, Urdu and Kurdish write otherwise or hardly use. */
  private val LITTLE = setOf(
    "به", "از", "که", "را", "رو", "این", "است", "آن", "اون", "بود", "برای", "می", "نمی", "یک", "یه", "شد", "کرد", "چه", "هر", "اگر", "اگه", "نیست", "هست", "شده", "های",
  )
  private val DOTS = Regex("\\S*(\\p{L})\\1{3,}\\S*")  // a row of dots in a list of contents, read as letters
  private val WORD = Regex("[\\p{L}\\p{M}]+")

  /** The letters of Persian and Arabic, whatever the language. */
  fun isArabicScript(text: String) = DOTS.replace(text, " ").let { t -> 2 * t.count { it in '\u0600'..'\u06FF' && it.isLetter() } >= t.count(Char::isLetter) }

  /** Null when the text is too short to tell. */
  fun isPersian(text: String): Boolean? {
    if (text.count(Char::isLetter) < 40) return null
    if (!isArabicScript(text)) return false
    val words = WORD.findAll(text).map { w -> w.value.filter(Char::isLetter).replace('ي', 'ی').replace('ك', 'ک') }.toList()
    return if (words.size < 60) null else words.count(LITTLE::contains) >= 0.03 * words.size
  }
}
