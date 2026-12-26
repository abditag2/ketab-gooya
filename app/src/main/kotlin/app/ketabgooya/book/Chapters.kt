package app.ketabgooya.book

/** One piece of a book in reading order, whatever file it came from. */
sealed interface Part {
  val text: String

  data class Title(override val text: String) : Part
  data class Paragraph(override val text: String) : Part
}

data class Chapter(val title: String, val paragraphs: List<String>)

/** Turns a book's parts into chapters that make sensible audio files: not tiny, not hours long. */
object Chapters {
  const val MIN_CHARS = 600        // shorter "chapters" (a title page, a stray heading) join the next one
  const val MAX_CHARS = 24_000     // about half an hour of speech

  fun of(parts: List<Part>): List<Chapter> {
    val out = mutableListOf<Chapter>()
    var title = ""
    var body = mutableListOf<String>()

    fun close() {
      if (body.isNotEmpty()) out += split(Chapter(title, body))
      body = mutableListOf()
    }
    for (p in parts) {
      val text = p.text.trim()
      if (text.none { it.isLetterOrDigit() }) continue
      if (p is Part.Title) {
        if (body.sumOf { it.length } >= MIN_CHARS) {
          close()
          title = text
        } else if (title.isEmpty()) {
          title = text
        }
        body += text  // the heading is read aloud too
      } else {
        body += text
      }
    }
    close()
    return out.mapIndexed { i, c -> if (c.title.isEmpty()) c.copy(title = "بخش ${SpeechText.persianDigits(i + 1)}") else c.copy(title = c.title.take(80)) }
  }

  private fun split(c: Chapter): List<Chapter> {
    if (c.paragraphs.sumOf { it.length } <= MAX_CHARS) return listOf(c)
    val pieces = mutableListOf(mutableListOf<String>())
    var size = 0
    for (p in c.paragraphs) {
      if (size > 0 && size + p.length > MAX_CHARS) {
        pieces += mutableListOf<String>()
        size = 0
      }
      pieces.last() += p
      size += p.length
    }
    if (pieces.size == 1) return listOf(c)
    return pieces.mapIndexed { i, p -> Chapter(if (c.title.isEmpty()) "" else "${c.title} (${SpeechText.persianDigits(i + 1)})", p) }
  }
}
