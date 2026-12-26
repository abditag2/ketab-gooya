package app.ketabgooya.book

/** One piece of a book in reading order, whatever file it came from. */
sealed interface Part {
  val text: String

  data class Title(override val text: String) : Part
  data class Paragraph(override val text: String) : Part
}

data class Chapter(val title: String, val paragraphs: List<String>) {
  val letters get() = paragraphs.sumOf { it.length }
}

/**
 * Cuts a book into chapters that make sensible audio files, not tiny and not hours long, while the book is still being
 * read: every [add] returns the chapters that are now complete, so the first can be heard long before the last page.
 */
class Chapters {
  var title = ""
  var piece = 0  // of a chapter too long for one file
  var count = 0  // chapters given out
  val body = mutableListOf<String>()
  val size get() = body.sumOf { it.length }

  // A book without headings is cut where we like, so its first parts are short: listening can start sooner.
  private val limit get() = if (title.isNotEmpty()) MAX_CHARS else minOf(MAX_CHARS, FIRST_CHARS shl count.coerceAtMost(8))

  fun add(p: Part): List<Chapter> {
    val text = p.text.trim()
    if (text.none { it.isLetterOrDigit() }) return emptyList()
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
    return out
  }

  fun finish(): List<Chapter> = close()

  private fun close(): List<Chapter> {
    if (body.isEmpty()) return emptyList()
    count++
    val name = when {
      title.isEmpty() -> "بخش ${SpeechText.persianDigits(count)}"
      piece > 0 -> "${title.take(80)} (${SpeechText.persianDigits(piece)})"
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

    fun of(parts: List<Part>): List<Chapter> = Chapters().run { parts.flatMap(::add) + finish() }
  }
}
