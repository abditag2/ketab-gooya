package app.ketabgooya.book

/** One piece of a book in reading order, whatever file it came from. */
sealed interface Part {
  val text: String

  data class Title(override val text: String) : Part
  data class Paragraph(override val text: String) : Part
}

data class Chapter(val title: String, val paragraphs: List<String>) {
  val letters get() = paragraphs.sumOf { it.length }

  /** Only Persian is read aloud. */
  val persian by lazy { Language.isPersian(paragraphs.joinToString(" ")) != false }
}

/**
 * Cuts a book into chapters that make sensible audio files, not tiny and not hours long, while the book is still being
 * read: every [add] returns the chapters that are now complete, so the first can be heard long before the last page.
 */
class Chapters {
  var title = ""
  var piece = 0  // of a chapter too long for one file
  var count = 0  // chapters given out
  var inSources = false  // a list of sources is not read aloud
  val body = mutableListOf<String>()
  val size get() = body.sumOf { it.length }

  // A book without headings is cut where we like, so its first parts are short: listening can start sooner.
  private val limit get() = if (title.isNotEmpty()) MAX_CHARS else minOf(MAX_CHARS, FIRST_CHARS shl count.coerceAtMost(8))

  fun add(p: Part): List<Chapter> {
    var text = p.text.trim()
    if (p is Part.Title && BARE_NUMBER.matches(text)) text = "فصل " + text.filter(Char::isDigit)
    if (text.none { it.isLetterOrDigit() }) return emptyList()
    inSources = SOURCES.matches(text) || inSources && p !is Part.Title && !isProse(text)
    if (inSources || p !is Part.Title && CAPTION.containsMatchIn(text)) return emptyList()
    val out = mutableListOf<Chapter>()
    if (p is Part.Title) {
      if (piece > 0 || size >= MIN_CHARS) {
        out += close()
        title = text
        piece = 0
      } else if (title.isEmpty()) {
        title = text
      }
    } else if (body.isNotEmpty() && size + text.length > limit) {
      if (piece == 0) piece = 1
      out += close()
      piece++
    }
    body += text  // the heading is read aloud too
    out += turn()
    return out
  }

  /** Where the book changes from Persian to another language or back, and stays there, a chapter ends: some editions have the original behind the translation. */
  private fun turn(): List<Chapter> {
    val now = Language.isPersian(body.last()) ?: return emptyList()
    val latin = !Language.isArabicScript(body.last())
    val from = body.indexOfLast { Language.isPersian(it) == !now || latin && Language.isArabicScript(it) } + 1  // a book's last words may be too few to tell by
    val before = body.take(from).joinToString(" ")
    if (body.drop(from).sumOf { it.length } < TURN || before.length < MIN_CHARS || Language.isPersian(before) != !now) return emptyList()
    val rest = body.drop(from)
    while (body.size > from) body.removeAt(body.size - 1)
    return close().also {
      title = if (now) "" else FOREIGN
      piece = 0
      body += rest
    }
  }

  fun finish(): List<Chapter> = close()

  private fun close(): List<Chapter> {
    if (body.isEmpty()) return emptyList()
    count++
    val name = when {
      title.isEmpty() -> "بخش ${SpeechText.persianDigits(count)}"
      piece > 0 -> "${title.take(80)}، قسمت ${SpeechText.persianDigits(piece)}"
      else -> title.take(80)
    }
    val c = Chapter(name, body.toList())
    body.clear()
    return listOf(c)
  }

  companion object {
    const val MIN_CHARS = 600        // shorter "chapters" (a title page, a stray heading) join the next one
    const val FIRST_CHARS = 6000     // about seven minutes
    const val MAX_CHARS = 24_000     // about half an hour of speech

    const val TURN = 1000            // this much in another language is no quotation
    const val FOREIGN = "متن غیرفارسی"

    private val SOURCES = Regex(
      "[\\d۰-۹.\\-–ـ\\s]*((فهرست )?(منابع|م[اآ]خذ)( و (م[اآ]خذ|منابع))?|کتاب[\\s\u200c]?نامه|کتاب[\\s\u200c]?شناسی|(sources|references|bibliography|works cited)( (in )?\\w+)?)[\\s:.]*",
      RegexOption.IGNORE_CASE,
    )
    private val BARE_NUMBER = Regex("[-ـ–.\\s]*[0-9۰-۹٠-٩]{1,3}[-ـ–.\\s]*")
    private const val N = "[0-9۰-۹٠-٩]{1,3}"
    private val CAPTION = Regex("^\\(?(تصویر|شکل|نمودار|جدول|نقشه|عکس)\\s?(شماره.? )?$N\\s?[-ـ–:.].{0,200}$|^\\(?(منبع|م[اآ]خذ)\\s?:.{1,80}$")
    private val YEAR = Regex("[0-9۰-۹٠-٩]{4}")

    /** Text of the book rather than an entry in a list of sources; so a missed heading cannot silence the rest. */
    private fun isProse(t: String) = t.length > 150 && !YEAR.containsMatchIn(t) && t.count { it in 'ء'..'ی' } > t.length / 2

    fun of(parts: List<Part>): List<Chapter> = Chapters().run { parts.flatMap(::add) + finish() }
  }
}
