package app.ketabgooya.voice

/** Text to clauses in phonemes. Foreign words are said in Persian sounds, as a Persian reader says them. */
class FrontEnd(private val pronouncer: Pronouncer, corrections: Map<String, String>, english: () -> EnglishPhonemizer) : AutoCloseable {
  private val english by lazy(english)  // most books never need its big dictionary
  private val rules = corrections.entries.filter { it.key.isNotBlank() }.sortedByDescending { it.key.length }.map { (from, to) ->
    Regex("(?<![\\p{L}\\p{N}\\u200c])${Regex.escape(from)}(?![\\p{L}\\p{N}\\u200c])") to to
  }

  fun clauses(text: String): List<String> {
    var s = text
    for ((pattern, to) in rules) s = pattern.replace(s, Regex.escapeReplacement(to))
    val out = mutableListOf<String>()
    var open = false  // the last clause goes on in the other language
    for (span in LanguageSpanSplitter.split(s)) {
      val said = if (span.lang == LanguageSpanSplitter.Lang.EN) english.clauses(span.text) else persian(span.text)
      if (said.isEmpty()) continue
      if (open && span.text.first() !in MARKS) out[out.lastIndex] += " " + said[0] else out += said[0]
      out += said.drop(1)
      open = span.text.last() !in MARKS
    }
    return out
  }

  private fun persian(text: String): List<String> =
    PersianPhonemeMapper.clauses(PersianTextNormalizer.normalize(text, convertEnglishUi = false))
      .filter { it.any(Char::isLetterOrDigit) }.let { if (it.isEmpty()) it else pronouncer.phonemes(it) }.filter { it.isNotBlank() }

  override fun close() = pronouncer.close()

  private companion object {
    const val MARKS = ".,;:!?،؛؟…—\"()«»"
  }
}
