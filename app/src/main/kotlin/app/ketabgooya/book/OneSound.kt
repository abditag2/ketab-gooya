package app.ketabgooya.book

import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Saying
import java.io.File

/**
 * One name, one sound. The vowel reader says a name that it does not know in this way here and in that way there. So the first time a rare word stands
 * in a book often enough, a few of its places decide together how it is said, and so it stays to the end of the book. [file] keeps it when the work stops.
 */
class OneSound(private val file: File, private val known: () -> Set<String>) {
  private var sure: Set<String>? = null  // the known words that the reader met so often that it needs no help with them
  private val met = HashSet<String>()
  private var seen = 0

  /** The settled words, as the corrections of a book are given to [app.ketabgooya.voice.FrontEnd]. */
  @Volatile var sayings: Map<String, Saying> = emptyMap()
    private set

  init {
    if (file.exists()) sayings = file.readLines().filter { '\t' in it }.associate { l -> l.split('\t').let { (word, signs) -> word to Saying(word, signs.split(' ').map(String::toInt)) } }
    met += sayings.keys
  }

  /** Settles the new rare words of [text], which is all that was read of the book so far. A minute or two for a novel, unless [go] says that it has to stop. */
  fun meet(text: List<String>, reader: Reader, go: () -> Boolean) {
    if (text.size == seen) return
    val sure = sure ?: known().filterTo(HashSet()) { reader.lessons(it) >= LESSONS }.also { sure = it }
    val new = HashMap<String, Saying>()
    for (f in RareWords.find(text, sure, MOST)) if (f.times >= OFTEN && f.word !in met) {
      if (!go()) return
      met += f.word
      RareWords.readings(f, reader)?.let { new[f.word] = Saying(f.word, it[0].signs) }
    }
    seen = text.size
    if (new.isEmpty()) return
    sayings = sayings + new
    val part = File(file.path + ".part")
    part.writeText(sayings.values.joinToString("") { "${it.text}\t${it.signs!!.joinToString(" ")}\n" })
    part.renameTo(file)
  }

  private companion object {
    const val LESSONS = 20
    const val OFTEN = 3
    const val MOST = 1000
  }
}
