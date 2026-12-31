package app.ketabgooya.book

/**
 * A chapter's heading in ornate letters comes out broken: "فصل" and "هشتم" as two paragraphs, or "فصل" and a few wrong letters.
 * The chapter before tells its number then.
 */
object Headings {
  private val ONES = listOf("یکم", "دوم", "سوم", "چهارم", "پنجم", "ششم", "هفتم", "هشتم", "نهم")
  private val ORDER = listOf("اول") + ONES.drop(1) +
    listOf("دهم", "یازدهم", "دوازدهم", "سیزدهم", "چهاردهم", "پانزدهم", "شانزدهم", "هفدهم", "هجدهم", "نوزدهم", "بیستم") + ONES.map { "بیست و $it" } +
    listOf("سی‌ام") + ONES.map { "سی و $it" } + listOf("چهلم") + ONES.map { "چهل و $it" } + listOf("پنجاهم")
  private val BROKEN = Regex("(فصل|بخش)(\\s+\\S{1,3})?")

  /** [title]: of the chapter that these [parts] go on with. */
  fun mend(parts: List<Part>, title: String): List<Part> {
    val out = mutableListOf<Part>()
    var last = title
    var i = 0
    while (i < parts.size) {
      val p = parts[i++]
      val text = p.text.trim()
      val word = BROKEN.matchEntire(text)?.groupValues?.get(1)?.takeIf { !TextFiles.isNumberedHeading(text) }
      val whole = parts.getOrNull(i)?.let { "$word ${it.text.trim()}" }
      if (word == null) out += p
      else if (text == word && whole != null && TextFiles.isNumberedHeading(whole)) { out += Part.Title(whole); i++ }
      else {
        val next = ORDER.indexOfFirst { last == "$word $it" }.let { if (it < 0) null else ORDER.getOrNull(it + 1) }
        if (next == null) out += p
        else {
          out += Part.Title("$word $next")
          var scraps = 0
          while (scraps < 3 && parts.getOrNull(i)?.let(::isScrap) == true) { i++; scraps++ }
        }
      }
      (out.last() as? Part.Title)?.let { last = it.text.trim() }
    }
    return out
  }

  private fun isScrap(p: Part) = p.text.trim().let { t -> t.count(Char::isLetterOrDigit) <= 4 && (t.lastOrNull() ?: ' ') !in ".!؟?:؛»" }
}
