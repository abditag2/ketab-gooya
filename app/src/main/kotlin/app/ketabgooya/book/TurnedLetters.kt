package app.ketabgooya.book

import app.ketabgooya.voice.WordLists
import app.ketabgooya.voice.WordLists.Companion.fold
import app.ketabgooya.voice.WordLists.Companion.isLetter
import java.io.File

/**
 * Many PDF fonts have one sign for لا, and programs that turn a PDF into text take it out the wrong way round: الغرتر for لاغرتر, باالرفتن for بالارفتن.
 * A word is put right if nobody knows it as it stands but knows it turned. A book has this fault in many words or in none, so nothing is touched
 * unless [ENOUGH] different words show it.
 */
object TurnedLetters {
  private const val ENOUGH = 5
  private const val OFTEN = 5  // a word that nobody knows and that comes back is somebody's name (روزالی), unless the lessons have met it turned
  private const val MET = 5
  private const val COMMON = 100
  private const val FAR = 20
  private const val MOST = 4  // places in one word
  private val WORD = Regex("[\\p{L}\\p{Mn}\u200c]+")

  /** [models]: the folder with the reader's word lists. */
  fun mend(parts: List<Part>, models: File) = mend(parts, WordLists(File(models, "reader_words.txt")))

  fun mend(parts: List<Part>, words: WordLists): List<Part> {
    val times = HashMap<String, Int>()
    for (p in parts) for (m in WORD.findAll(p.text)) letters(m.value).takeIf { it.length > 2 }?.let { times.merge(it, 1, Int::plus) }
    val (new, usual) = times.keys.filter(::suspicious).mapNotNull { word -> turned(word, words)?.let { word to it } }.partition { (word, _) -> !words.knows(word) }
    val right = new.filter { (word, it) -> times.getValue(word) <= OFTEN || words.times(it) >= MET }.toMap().toMutableMap()
    if (right.size < ENOUGH) return parts
    // In such a book also a word that somebody knows, if it is far more usual turned and the book never has it right (حاال, کالس).
    right += usual.filter { (word, it) -> it !in times && words.times(it) >= maxOf(COMMON, FAR * words.times(word)) }
    return parts.map { p ->
      val text = WORD.replace(p.text) { m ->
        val new = right[letters(m.value)] ?: return@replace m.value
        var at = 0
        m.value.map { if (isLetter(it)) new[at++] else it }.joinToString("")
      }
      if (text == p.text) p else if (p is Part.Title) Part.Title(text) else Part.Paragraph(text)
    }
  }

  private fun letters(word: String) = String(word.filter(::isLetter).map(::fold).toCharArray())

  private fun suspicious(word: String) = word.length > 2 && (0 until word.length - 1).any { word[it] in "اأآ" && word[it + 1] == 'ل' }

  /** [word] with one or several of its ال turned into لا, if that is a word. */
  private fun turned(word: String, words: WordLists): String? {
    var ways = setOf(word)
    for (k in (0 until word.length - 1).filter { word[it] in "اأآ" && word[it + 1] == 'ل' }.take(MOST))
      ways = ways + ways.filter { it[k] in "اأآ" && it[k + 1] == 'ل' }.map { it.substring(0, k) + it[k + 1] + it[k] + it.substring(k + 2) }
    return (ways - word).filter(words::knows).maxByOrNull(words::times)
  }
}
