package app.ketabgooya.voice

import app.ketabgooya.book.OneSound

/** Text to clauses in phonemes. Foreign words are said in Persian sounds, as a Persian reader says them. */
class FrontEnd(private val reader: Reader, private val corrections: () -> Map<String, Saying>, private val breaths: Breaths? = null, private val names: OneSound? = null, english: () -> EnglishPhonemizer) : AutoCloseable {
  private val english by lazy(english)  // most books never need its big dictionary

  /** What people said about words, of two kinds: another spelling for whatever is printed, and how a Persian word is read, sign by sign. */
  private class Rules(val from: Map<String, Saying>) {
    private val readings = from.entries.filter { it.value.signs != null }
    val signs = readings.associate { it.value.text to it.value.signs!! }
    val spellings = from.entries.filter { it.key.isNotBlank() && it.value.signs == null }.sortedByDescending { it.key.length }.map { (word, to) ->
      Regex("(?<![\\p{L}\\p{N}\\u200c])${Regex.escape(word)}(?![\\p{L}\\p{N}\\u200c])") to to.text
    }
    val asHeard = readings.filter { it.key != it.value.text }.map { (word, to) ->  // also before an ending: ژوزه‌ها
      Regex("(?<![\\p{L}\\p{M}])${word.toList().joinToString("\\p{M}*")}\\p{M}*(?![\\p{L}\\p{M}])") to to.text
    }
  }

  private var rules = Rules(emptyMap())

  private fun List<Pair<Regex, String>>.on(text: String) = fold(text) { s, (pattern, to) -> pattern.replace(s, Regex.escapeReplacement(to)) }
  private fun corrected(text: String) = rules.spellings.on(text)
  private fun standard(text: String) = rules.asHeard.on(StandardText.of(text))

  private fun refresh() = (names?.sayings.orEmpty() + corrections()).let { if (it != rules.from) rules = Rules(it) }  // an answer given while the book is being made holds from the next sentence on

  /** To be told before a chapter is said: [text] is all that was read of the book so far. Its names get their sound, unless [go] says that it has to stop. */
  fun meet(text: List<String>, go: () -> Boolean = { true }) { names?.meet(text, reader, go) }

  /** [text] for a voice that reads letters ([BigVoice]): with its vowels and ezafes written in. Foreign words stay as they are. */
  fun marked(text: String, before: String = "", after: String = ""): String {
    refresh()
    val spans = LanguageSpanSplitter.split(corrected(text))
    return spans.withIndex().joinToString(" ") { (i, span) ->
      if (span.lang == LanguageSpanSplitter.Lang.EN) span.text else reader.marked(
        standard(span.text),
        standard(corrected(before) + " " + spans.take(i).joinToString(" ") { it.text }),
        standard(spans.drop(i + 1).joinToString(" ") { it.text } + " " + corrected(after)),
        rules.signs,
      )
    }.replace(SPACE_BEFORE_MARK, "$1").trim()
  }

  /** [before] and [after]: what stands around [text] in its paragraph. [together]: with [TOGETHER] after the words that belong to the next one. */
  fun clauses(text: String, before: String = "", after: String = "", together: Boolean = false): List<String> {
    refresh()
    val out = mutableListOf<String>()
    var open = false  // the last clause goes on in the other language
    val spans = LanguageSpanSplitter.split(corrected(text))
    for ((i, span) in spans.withIndex()) {
      val said = if (span.lang == LanguageSpanSplitter.Lang.EN) english.clauses(span.text)
        else persian(span.text, corrected(before) + " " + spans.take(i).joinToString(" ") { it.text }, spans.drop(i + 1).joinToString(" ") { it.text } + " " + corrected(after), together)
      if (said.isEmpty()) continue
      if (open && span.text.first() !in MARKS) out[out.lastIndex] += " " + said[0] else out += said[0]
      out += said.drop(1)
      open = span.text.last() !in MARKS
    }
    return out
  }

  /** A word that ends in [BREATH] is one after which a narrator would pause though no comma is printed. */
  private fun persian(text: String, before: String, after: String, together: Boolean): List<String> {
    val clauses = reader.clauses(standard(text), standard(before), standard(after), rules.signs)
    val written = clauses.map { c -> c.map { it.written } }
    val pauses = breaths?.after(written)
    val none = if (together) breaths?.never(written) else null
    return clauses.mapIndexed { k, words -> words.mapIndexed { i, w -> if (pauses != null && i in pauses[k]) w.said + BREATH else if (none != null && i in none[k]) w.said + TOGETHER else w.said }.joinToString(" ").let { if (k < clauses.lastIndex || text.last() in MARKS) it.replace(LAST_EZAFE, "") else it } }
  }

  override fun close() = reader.close()

  companion object {
    const val BREATH = '/'
    const val TOGETHER = '+'
    private val SPACE_BEFORE_MARK = Regex(" +([.،؛:!؟…»)])")
    private val LAST_EZAFE = Regex("-y?e$")  // before a mark there is none
    private const val MARKS = ".,;:!?،؛؟…—\"()«»"
  }
}
