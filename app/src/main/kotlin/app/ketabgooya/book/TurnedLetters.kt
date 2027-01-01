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
  private const val OFTEN = 5  // an unknown word that comes back is somebody's name (روزالی), unless it is a very common word turned (حاال)
  private const val COMMON = 100
  private const val MOST = 4  // places in one word
  private val WORD = Regex("[\\p{L}\\p{Mn}\u200c]+")

  /** [models]: the folder with the reader's word lists. */
  fun mend(parts: List<Part>, models: File) = mend(parts, WordLists(File(models, "reader_words.txt")))

  fun mend(parts: List<Part>, words: WordLists): List<Part> {
    val times = HashMap<String, Int>()
    for (p in parts) for (m in WORD.findAll(p.text)) letters(m.value).takeIf(::suspicious)?.let { times.merge(it, 1, Int::plus) }
    val right = times.mapNotNull { (word, n) -> turned(word, words)?.takeIf { n <= OFTEN || words.times(it) >= COMMON }?.let { word to it } }.toMap()
    if (right.size < ENOUGH) return parts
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

  /** [word] with one or several of its ال turned into لا, if that is a word and [word] is none. */
  private fun turned(word: String, words: WordLists): String? {
    if (words.knows(word)) return null
    var ways = setOf(word)
    for (k in (0 until word.length - 1).filter { word[it] in "اأآ" && word[it + 1] == 'ل' }.take(MOST))
      ways = ways + ways.filter { it[k] in "اأآ" && it[k + 1] == 'ل' }.map { it.substring(0, k) + it[k + 1] + it[k] + it.substring(k + 2) }
    return (ways - word).filter(words::knows).maxByOrNull(words::times)
  }
}
