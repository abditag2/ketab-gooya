package app.ketabgooya.book

import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Reading
import app.ketabgooya.voice.Readings
import app.ketabgooya.voice.StandardText
import kotlin.math.abs

/** Finds the words of a book that the vowel reader may not know: names, and words that it hardly met in its lessons. Only counts; no model. */
object RareWords {
  /** [places]: where it stands, a few of all [times]. */
  class Found(val word: String, val times: Int, val places: List<SpeechText.Utterance>)

  private const val PLACES = 3
  private const val LONGEST = 200  // letters of a sentence that is shown

  private const val AROUND = 100  // letters before and after a sentence that the vowel reader sees too

  private val WORD = Regex("[\\u0621-\\u063A\\u0641-\\u0652\\u0670-\\u06D3\\u200c]+")
  private val PARTS = Regex("\u200c(?:ال.*)?")  // رئیس‌الوزرا is one word: its end alone is no name
  private val VOWELS = '\u064b'..'\u0652'  // a word that has them needs no question
  private val ENDINGS = "هایی هایم هایت هایش هایمان هایتان هایشان های ها ام ات اش ای اند ایم اید مان تان شان ترین ی م ت ش ند ید یم که".split(' ')
  private val BEGINNINGS = listOf("نمی", "می", "بی", "ب", "ن")
  private val GLUED = listOf("و", "در", "از", "به")  // a space that was not printed or not read: ودر، ازمرگ

  /** A word the reader knows, with an ending or beginning. It is not asked about either: مردش may be read in two ways, as مرد may. */
  private fun derived(word: String, known: Set<String>): Boolean {
    var stems = setOf(word)
    repeat(2) { stems = stems + stems.flatMap { s -> ENDINGS.filter { s.endsWith(it) && s.length - it.length >= 2 }.map(s::removeSuffix) } }
    stems = stems + stems.flatMap { s -> BEGINNINGS.filter { s.startsWith(it) && s.length - it.length >= 2 }.map(s::removePrefix) }
    return stems.any { it in known } || word.replace('ئ', 'ی') in known || word.replace('ک', 'گ') in known ||  // آشنائی as it was once written; جنک badly read
       GLUED.any { word.startsWith(it) && word.length - it.length >= 3 && word.removePrefix(it) in known }
  }

  /** The most frequent rare words that stand in the book twice or more, at most [most]. Of ژوزه‌ها only ژوزه counts: the parts at a half space are words of their own. */
  fun find(paragraphs: List<String>, known: Set<String>, most: Int): List<Found> {
    val at = LinkedHashMap<String, MutableList<Int>>()
    val rare = HashMap<String, Boolean>()
    paragraphs.forEachIndexed { i, p ->
      for (m in WORD.findAll(p)) if (Readings.letters(m.value) !in known && m.value.count { it in VOWELS } < 2) for (part in m.value.split(PARTS)) {
        val w = Readings.letters(part)
        if (rare.getOrPut(w) { w.length in 3..20 && w !in known && w !in ENDINGS && !derived(w, known) }) at.getOrPut(w) { mutableListOf() } += i
      }
    }
    // of دررم and رمی only رم, if that stands in the book too
    fun ofAnother(word: String) = GLUED.any { word.startsWith(it) && word.removePrefix(it) in at } || ENDINGS.any { word.endsWith(it) && word.removeSuffix(it) in at }
    return at.entries.asSequence().filter { it.value.size >= 2 && !ofAnother(it.key) }.sortedByDescending { it.value.size }.mapNotNull { (word, all) ->
      val here = all.distinct()
      val some = List(PLACES * 2) { here[it * (here.size - 1) / (PLACES * 2 - 1)] }.distinct()  // from the beginning, the middle and the end of the book
      val places = some.mapNotNull { i -> SpeechText.utterances(paragraphs[i]).find { place(it.text, word) != null && isPersian(it.text, known) } }.distinctBy { it.text }.take(PLACES)
      if (places.isEmpty()) null else Found(word, all.size, places)
    }.take(most).toList()
  }

  /** How a word can be read, by the average of its places, the likeliest first. Null if the reader does not find it there, or if it is two words without their space. */
  fun readings(f: Found, reader: Reader): List<Reading>? {
    if (reader.isJoined(f.word)) return null
    val odds = f.places.mapNotNull { u -> reader.odds(read(u), f.word) }
    if (odds.isEmpty()) return null
    val mean = List(f.word.length) { k -> DoubleArray(Reader.SIGNS) { s -> odds.sumOf { it[k][s] } / odds.size } }
    return Readings.checked(f.word, Readings.likely(f.word, mean), reader.listed(f.word, mean.map { p -> p.indices.maxBy { p[it] } }))
  }

  /** A place as the vowel reader gets it. */
  fun read(u: SpeechText.Utterance) = listOf(
    if (u.before.length > AROUND) u.before.takeLast(AROUND).substringAfter(' ') else u.before, u.text, if (u.after.length > AROUND) u.after.take(AROUND).substringBeforeLast(' ') else u.after,
  ).map(StandardText::of).filter { it.isNotEmpty() }.joinToString(" ")

  /** Where [word] stands in [text], without endings after a half space. */
  fun place(text: String, word: String): IntRange? {
    for (m in WORD.findAll(text)) {
      var from = m.range.first
      for (part in m.value.split('\u200c')) {
        if (Readings.letters(part) == word) return from until from + part.length
        from += part.length + 1
      }
    }
    return null
  }

  /** Mostly words that the reader knows. Arabic verses, and pages that were read badly, are no use for a question. */
  private fun isPersian(text: String, known: Set<String>): Boolean {
    if (text.count { it in VOWELS } > text.length / 15) return false
    val words = WORD.findAll(StandardText.of(text)).map { Readings.letters(it.value) }.filter { it.isNotEmpty() }.toList()
    return words.count { it in known || derived(it, known) } >= words.size * 0.6
  }

  /** The sentence to show for a word: of its places the one of the handiest length, cut around the word if it is long. */
  fun sentence(found: Found): String {
    val text = found.places.minBy { abs(it.text.length - 80) }.text
    if (text.length <= LONGEST) return text
    val from = (checkNotNull(place(text, found.word)).first - LONGEST / 2).coerceIn(0, text.length - LONGEST + 2)
    val to = from + LONGEST - 2
    val begin = if (from == 0) 0 else text.indexOf(' ', from) + 1
    val end = if (to == text.length) to else text.lastIndexOf(' ', to)
    return (if (begin == 0) "" else "…") + text.substring(begin, end) + if (end == text.length) "" else "…"
  }
}
