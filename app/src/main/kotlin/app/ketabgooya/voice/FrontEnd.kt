package app.ketabgooya.voice

/** Text to clauses in phonemes. Foreign words are said in Persian sounds, as a Persian reader says them. */
class FrontEnd(private val reader: Reader, corrections: Map<String, String>, private val breaths: Breaths? = null, english: () -> EnglishPhonemizer) : AutoCloseable {
  private val english by lazy(english)  // most books never need its big dictionary
  private val rules = corrections.entries.filter { it.key.isNotBlank() }.sortedByDescending { it.key.length }.map { (from, to) ->
    Regex("(?<![\\p{L}\\p{N}\\u200c])${Regex.escape(from)}(?![\\p{L}\\p{N}\\u200c])") to to
  }

  private fun corrected(text: String) = rules.fold(text) { s, (pattern, to) -> pattern.replace(s, Regex.escapeReplacement(to)) }

  /** [before] and [after]: what stands around [text] in its paragraph. */
  fun clauses(text: String, before: String = "", after: String = ""): List<String> {
    val out = mutableListOf<String>()
    var open = false  // the last clause goes on in the other language
    val spans = LanguageSpanSplitter.split(corrected(text))
    for ((i, span) in spans.withIndex()) {
      val said = if (span.lang == LanguageSpanSplitter.Lang.EN) english.clauses(span.text)
        else persian(span.text, corrected(before) + " " + spans.take(i).joinToString(" ") { it.text }, spans.drop(i + 1).joinToString(" ") { it.text } + " " + corrected(after))
      if (said.isEmpty()) continue
      if (open && span.text.first() !in MARKS) out[out.lastIndex] += " " + said[0] else out += said[0]
      out += said.drop(1)
      open = span.text.last() !in MARKS
    }
    return out
  }

  /** A word that ends in [BREATH] is one after which a narrator would pause though no comma is printed. */
  private fun persian(text: String, before: String, after: String): List<String> {
    val clauses = reader.clauses(StandardText.of(text), StandardText.of(before), StandardText.of(after))
    val pauses = breaths?.after(clauses.map { c -> c.map { it.written } })
    return clauses.mapIndexed { k, words -> words.mapIndexed { i, w -> if (pauses != null && i in pauses[k]) w.said + BREATH else w.said }.joinToString(" ").let { if (k < clauses.lastIndex || text.last() in MARKS) it.replace(LAST_EZAFE, "") else it } }
  }

  override fun close() = reader.close()

  companion object {
    const val BREATH = '/'
    private val LAST_EZAFE = Regex("-y?e$")  // before a mark there is none
    private const val MARKS = ".,;:!?،؛؟…—\"()«»"
  }
}
