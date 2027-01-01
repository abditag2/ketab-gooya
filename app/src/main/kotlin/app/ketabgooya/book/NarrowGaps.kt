package app.ketabgooya.book

/**
 * In some prints the long stroke of ک and گ hangs over the letter before it, and the page reader takes the gap between two words for a half space: خوانندگان‌گرامی, است‌که.
 * Read as one word, they lose the ezafe between them. «که» betrays such a print: in others hardly one of 300 stands behind a half space.
 */
object NarrowGaps {
  private const val HALF = '\u200c'
  private const val ENOUGH = 10  // «که» that it takes to tell
  private const val SHARE = 0.05
  private val BEFORE = "می نمی برمی بازمی درمی فرومی به بی هم هیچ این آن همین همان چنان چه یک چند دو سه نیم هر همه دست پیش پس کم پر".split(' ').toSet()  // these lean on what follows
  private val AFTER = Regex("(کن|کنان|کار|کاره|کش|کشان|کوب|کوش|کاو|کده|کرده|گاه|گونه|گانه|گیر|گرفته|گذار|گزار|گر|گرا|گرد|گردان|گشا|گسیخته|گو|گفته)(ی|یی|ای|ا|ان|انه|یان|یانه|ها|های|هایی|نده|نده‌ی|ندگان)?")  // and these on what stands before

  private val GLUED = Regex("(?<=[آادذرزژو])که(?!\\p{L})")  // here there is no gap at all: بودکه
  private val WORDS = "سرکه برکه ترکه درکه هرکه شوکه معرکه متروکه مبارکه محرکه متحرکه مدرکه متارکه مشترکه پوکه بوکه دوکه".split(' ').toSet()

  /** Whether [lines] come from such a print. */
  fun found(lines: List<String>): Boolean {
    val words = lines.flatMap { it.split(' ') }.map { w -> w.filter { it.isLetter() || it == HALF } }
    val half = words.count { it.endsWith("${HALF}که") }
    val all = half + words.count { it == "که" }
    return all >= ENOUGH && half > SHARE * all
  }

  fun open(part: Part): Part = if (part is Part.Title) Part.Title(open(part.text)) else Part.Paragraph(open(part.text))

  /** [text] with its spaces before ک and گ. */
  fun open(text: String): String = text.split(' ').joinToString(" ") { word ->
    val parts = word.split(HALF)
    parts.drop(1).foldIndexed(parts[0]) { i, out, part ->
      val letters = part.filter { it.isLetter() }
      val lost = letters.length > 1 && letters[0] in "کگ" && parts[i].filter { it.isLetter() } !in BEFORE && !AFTER.matches(letters)
      out + (if (lost) ' ' else HALF) + part
    }.let { w -> if (w.substringAfterLast(HALF).filter { it.isLetter() } in WORDS) w else GLUED.replace(w, " که") }
  }
}
