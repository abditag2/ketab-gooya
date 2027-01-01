package app.ketabgooya.book

/** Prepares printed text for a voice: removes what only makes sense on paper and cuts it into short utterances. */
object SpeechText {
  /** What the voice says in one go, and the silence after it. [before] and [after]: what stands around it in its paragraph, which tells how to read it. */
  data class Utterance(val text: String, val pauseMs: Int, val before: String = "", val after: String = "")

  private const val MAX_CHARS = 160
  private const val MAX_CLAUSE = 320  // words without any mark between them; the voice finds the places to breathe itself
  private const val AROUND = 160  // letters of the paragraph before and after an utterance; more did not help
  // put between two utterances, which bring about 0.25 s of quiet with them: in all 0.55 s after a sentence and 1.1 s after a paragraph, as in audiobooks
  private const val PAUSE_CLAUSE = 80
  private const val PAUSE_NONE = 0
  private const val PAUSE_SENTENCE = 300
  const val PAUSE_PARAGRAPH = 850

  private const val DIGIT = "[0-9۰-۹٠-٩]"
  private const val LETTER = "[\\u0621-\\u064A\\u066E-\\u06D3\\u06FA-\\u06FC]"

  private val BRACKET_MARK = Regex("\\s?[(\\[]\\s?(?:$DIGIT{1,3}|\\*+)\\s?[)\\]]")
  private val GLUED_MARK = Regex("(?<=$LETTER)(?:$DIGIT{1,2}|\\*+)(?!$DIGIT)(?=[\\s.,،؛:!؟»)]|$)")
  private val OLD_YE = Regex("ة(?:\\u0654|(?=\\s(?!ال)))")  // `خونة تو`, as old books print `خونه‌ی تو`; not `دایرة المعارف`
  private val STARS = Regex("[*†‡■□●•▪◆]+")
  private val URL = Regex("(?:https?://|www\\.)\\S+|\\b[\\w-]+(?:\\.[\\w-]+)*\\.(?:com|ir|org|net|me)\\b\\S*|[@＠]\\w+")
  private val THOUSANDS = Regex("(?<=$DIGIT)[٬,](?=$DIGIT{3}(?!$DIGIT))")
  private val DATE = Regex("(?<!$DIGIT)($DIGIT{1,4})\\s?/\\s?($DIGIT{1,2})\\s?/\\s?($DIGIT{1,4})(?!$DIGIT)")
  private val RANGE = Regex("(?<=$DIGIT)\\s?[-–—]\\s?(?=$DIGIT)")
  private val BROKEN_PREFIX = Regex("(?<=^|[\\s«(])(ن?می)[\\s\\u200c]+(?=$LETTER)")
  private val SPEAKER = Regex("^[_+×~–—-]+\\s*(?=$LETTER)")  // `_سلام` and `+سلام` in the talk of novels from the web
  private val SPACES = Regex("[\\s\\u00a0\\ufeff]+")
  // `نداری.تو هنوز`: many books have no space after the mark. Not after one letter: `م.ا. به‌آذین`, `ه.ش`.
  private val GLUED_END = Regex("(?<=$LETTER[$LETTER\\u200c\\u064B-\\u0652]{0,30}$LETTER[\\u064B-\\u0652]?\\s?(?:[.!?؟…]{1,9}[»\"”)\\]]{0,2}|[»\"”)\\]]{1,2}[.!?؟…]{1,9}|[،؛:]))(?=[«\"“(\\[]?$LETTER)")
  private val SENTENCE_END = Regex("(?<=[!?؟]|(?<![.…])\\.)[»\"”)\\]]*\\s+")
  private val CLAUSE_END = Regex("(?<! و،)(?<=[،؛:;,—…]|\\.\\.)[»\"”)\\]]*\\s+")  // `...` is a breath, not an end: some books have it every few words
  private val MONTHS = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
  )
  private val ABBREVIATIONS = listOf(
    Regex("(?<!$LETTER)ه\\s?\\.\\s?ش(?!$LETTER)\\.?") to "هجری شمسی",
    Regex("(?<!$LETTER)ه\\s?\\.\\s?ق(?!$LETTER)\\.?") to "هجری قمری",
    Regex("(?<=$DIGIT)\\s?ه[\\sـ.]{0,4}ق(?!$LETTER)\\.?") to " هجری قمری",  // ۶۶۸ هـق
    Regex("(?<=$DIGIT)\\s?ه[\\sـ.]{0,4}ش(?!$LETTER)\\.?") to " هجری شمسی",
    Regex("(?<!$LETTER)ق\\s?\\.\\s?م(?!$LETTER)\\.?") to "قبل از میلاد",
    Regex("\\(\\s?(ص)\\s?\\)") to "صلی الله علیه و آله",
    Regex("\\(\\s?(ع)\\s?\\)") to "علیه السلام",
    Regex("(?<!$LETTER)ص\\s?\\.?\\s?(?=$DIGIT)") to "صفحه‌ی ",
    Regex("(?<!$LETTER)ج\\s?\\.\\s?(?=$DIGIT)") to "جلد ",
    Regex("(?<!$LETTER)دکتر\\s?\\.") to "دکتر",
  )

  fun persianDigits(n: Int): String = n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

  private fun number(s: String): Int = s.fold(0) { a, c -> a * 10 + Character.digit(c, 10) }

  /** Cleans one paragraph; the words stay as printed. */
  fun clean(paragraph: String): String {
    var s = URL.replace(paragraph, " ")
    for ((pattern, words) in ABBREVIATIONS) s = pattern.replace(s, words)
    s = BRACKET_MARK.replace(s, "")
    s = GLUED_MARK.replace(s, "")
    s = STARS.replace(s, " ")
    s = OLD_YE.replace(s, "ه\u200cی")
    s = THOUSANDS.replace(s, "")
    s = DATE.replace(s) { date(it) }
    s = RANGE.replace(s, " تا ")
    s = GLUED_END.replace(s, " ")
    s = SPACES.replace(s, " ").trim()
    s = SPEAKER.replace(s, "")
    return BROKEN_PREFIX.replace(s) { it.groupValues[1] + "\u200c" }
  }

  /** 1402/05/12 or 12/05/1402 in the Persian calendar is said with the month's name; other dates as three numbers. */
  private fun date(m: MatchResult): String {
    val (a, b, c) = m.destructured.toList().map(::number)
    val (year, day) = if (m.groupValues[1].length == 4) a to c else c to a
    val said = when {
      b !in 1..12 || day !in 1..31 -> return m.value.replace("/", " ")
      year in 1200..1499 -> "$day ${MONTHS[b - 1]} $year"
      else -> "$day $b $year"
    }
    return said.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")
  }

  private val OPENERS = setOf("و", "ولی", "اما", "تا", "یا", "چون", "زیرا", "اگر", "بلکه", "وقتی")

  /** A paragraph as utterances of about [MAX_CHARS] letters, cut at sentence ends, then clauses; only a huge clause is cut between words. */
  fun utterances(paragraph: String): List<Utterance> {
    val text = clean(paragraph)
    val out = mutableListOf<Utterance>()
    for (sentence in text.split(SENTENCE_END)) {
      val pieces = pack(sentence.trim())
      pieces.forEachIndexed { i, p ->
        val pause = if (i == pieces.lastIndex) PAUSE_SENTENCE else if (p.last().let { it.isLetterOrDigit() || it == '\u200c' }) PAUSE_NONE else PAUSE_CLAUSE
        if (p.any { it.isLetterOrDigit() }) out += Utterance(p, pause)
      }
    }
    if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(pauseMs = PAUSE_PARAGRAPH)
    return out.mapIndexed { i, u ->
      u.copy(before = out.take(i).joinToString(" ") { it.text }.takeLast(AROUND).let { if (it.length < AROUND) it else it.substringAfter(' ') },
        after = out.drop(i + 1).joinToString(" ") { it.text }.take(AROUND).let { if (it.length < AROUND) it else it.substringBeforeLast(' ') })
    }
  }

  private fun pack(sentence: String): List<String> {
    if (sentence.length <= MAX_CHARS) return listOf(sentence)
    val atoms = sentence.split(CLAUSE_END).flatMap { clause ->
      if (clause.length <= MAX_CLAUSE) listOf(clause) else breaths(clause)
    }
    return atoms.chunkedBy(MAX_CHARS)
  }

  /** A clause too long even for the voice, cut before words that open a new thought where there are any. */
  private fun breaths(clause: String): List<String> {
    val out = mutableListOf<String>()
    var words = clause.split(' ')
    while (words.isNotEmpty()) {
      var fits = 0
      var size = 0
      while (fits < words.size && (fits == 0 || size + words[fits].length < MAX_CLAUSE)) size += words[fits++].length + 1
      if (fits < words.size) fits = (fits downTo fits / 2 + 1).firstOrNull { words[it] in OPENERS } ?: fits
      out += words.take(fits).joinToString(" ")
      words = words.drop(fits)
    }
    return out
  }

  /** Joins neighbours with spaces while the result stays within [max] characters. */
  private fun List<String>.chunkedBy(max: Int): List<String> {
    val out = mutableListOf<String>()
    for (s in this) {
      if (out.isNotEmpty() && out.last().length + 1 + s.length <= max) out[out.lastIndex] = out.last() + " " + s else out += s
    }
    return out
  }
}
