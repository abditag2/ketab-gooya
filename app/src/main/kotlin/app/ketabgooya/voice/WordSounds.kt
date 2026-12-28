package app.ketabgooya.voice

/**
 * How common words are said: `word<TAB>sounds[|other sounds]`, the usual way first, counted in public data (HomoRich, CC0)
 * with corrections of our own. The model guesses every word from its letters and sometimes gives a common word the wrong
 * vowels. What it said stays when the table allows it; otherwise the usual way is said. Whether an ezafe follows is still
 * the model's decision: only it has seen the sentence.
 */
class WordSounds(lines: Sequence<String>) {
  private val table = HashMap<String, List<String>>()

  init {
    for (line in lines) {
      val tab = line.indexOf('\t')
      if (tab > 0) table[line.substring(0, tab)] = line.substring(tab + 1).split('|')
    }
  }

  /**
   * [said]: the model's sounds for [written], an ezafe as `-e` or `-ye`. Gives the sounds of each written word; where the
   * model wrote two words as one, or one as two, they are told apart by their letters.
   */
  fun repair(written: List<String>, said: List<String>): List<String> {
    val words = written.map(::plain)
    val sounds = if (words.size == said.size) said else split(words, said) ?: return said
    if (words.any { it.isEmpty() } || sounds.any { EZAFE.replace(it, "").isEmpty() }) return said
    val right = unsaid(words, words.indices.map { word(words[it], sounds[it]) })
    return if (said.size > words.size) spaced(right, sounds, said) else right
  }

  /**
   * An ezafe that the model writes and a narrator does not say, counted in eight hours of recordings: on را and این, before
   * را و که است برای از (not در: it is also a door), and a second one on a word that already has one (`bedune-ye`).
   */
  private fun unsaid(words: List<String>, sounds: List<String>) = sounds.mapIndexed { i, q ->
    val mark = EZAFE.find(q) ?: return@mapIndexed q
    val base = q.substring(0, mark.range.first)
    when {
      words[i].last() == 'ی' && base.last() in "Aou" -> q  // barA-ye, ru-ye: the ending is the word's own
      words[i] in NEVER || words.getOrNull(i + 1) in BEFORE -> base
      mark.value == "-ye" && base.endsWith("e") && words[i].last() !in "هیاوآء" -> base.dropLast(1) + "-e"
      else -> q
    }
  }

  /** A written word that the model said as two (`?a?sAb xordkon`) keeps the model's space, unless the table changed it. */
  private fun spaced(right: List<String>, sounds: List<String>, said: List<String>): List<String> {
    val ends = said.runningFold(0) { at, s -> at + s.length }
    var at = 0
    return right.indices.map { i ->
      val from = ends.indexOf(at)
      at += sounds[i].length
      val to = ends.indexOf(at)
      if (right[i] == sounds[i] && from >= 0 && to > from + 1) said.subList(from, to).joinToString(" ") else right[i]
    }
  }

  private fun word(w: String, said: String): String {
    val mark = EZAFE.find(said)
    var base = letters(w, if (mark != null) said.substring(0, mark.range.first) else said)
    var ezafe = mark != null
    if (w.last() == 'ی' && INSIDE.containsMatchIn(base)) {  // hAye is hA with its ezafe
      base = base.dropLast(2)
      ezafe = true
    }
    val ways = table[w]
    if (ways != null) {
      val same = ways.firstOrNull { key(it) == key(base) }
      if (same == null && !ezafe) {
        for (end in listOf("ye", "e")) {  // kenAre is kenAr with its ezafe
          if (base.endsWith(end) && (ways.any { key(it) == key(base.dropLast(end.length)) } || w.last() !in "هیوا" && !ways[0].endsWith("e"))) ezafe = true
        }
      }
      base = same ?: ways[0]
    }
    return if (ezafe) base + (if (base.last() in "aeiouA") "-ye" else "-e") else base
  }

  /** Slips of the model that the letters show: `sh` for `S`, a lost `h` of the plural, endings such as `hAyaS`. */
  private fun letters(w: String, said: String): String {
    var q = said
    repeat(w.count { it == 'ش' } - q.count { it == 'S' }) { q = q.replaceFirst("sh", "S") }
    if ('ژ' in w && 'Z' !in q) q = q.replaceFirst("zh", "Z")
    if (('غ' in w || 'ق' in w) && 'q' !in q) q = q.replaceFirst("gh", "q")
    if ("ها" in w && "hA" !in q) {
      val i = q.lastIndexOf('A')
      if (i > 0) q = q.substring(0, i) + "h" + q.substring(i)
    }
    val end = ENDS.firstOrNull { w.endsWith(it.first) } ?: return q
    return end.second.replace(q, end.third)
  }

  private fun split(words: List<String>, said: List<String>): List<String>? {
    if (words.size > LONGEST) return null
    val fits = words.map { Spelling.fits(it) ?: return null }
    val all = Regex(fits.joinToString(" ?") { "($it(?:-?ye|-?e)?)" })
    return all.matchEntire(said.joinToString(""))?.groupValues?.drop(1)
  }

  companion object {
    private const val LONGEST = 40  // words in a clause that is still taken apart
    private val EZAFE = Regex("-(ye|e)$")
    private val NEVER = setOf("را", "این")
    private val BEFORE = setOf("را", "و", "که", "است", "برای", "از")
    private val INSIDE = Regex("[Aou]ye$")
    private val DOUBLE = Regex("([^aeiouA])\\1")
    private val MARKS = Regex("[\\u064b-\\u0655\\u0670\\u0640]")
    private val ENDS = listOf(
      Triple("هایشان", Regex("h?Aye?[sS]h?[aA]n$"), "hAyeSAn"), Triple("هایمان", Regex("h?Aye?m[aA]n$"), "hAyemAn"),
      Triple("هایتان", Regex("h?Aye?t[aA]n$"), "hAyetAn"), Triple("هایش", Regex("h?Ay[ae]S$"), "hAyaS"),
      Triple("هایم", Regex("h?Ay[ae]m$"), "hAyam"), Triple("هایت", Regex("h?Ay[ae]t$"), "hAyat"),
    )

    /** Two ways to write the same sounds: a doubled consonant or not, a glottal stop or not. */
    private fun key(q: String) = DOUBLE.replace(q.replace("?", ""), "$1").replace("iy", "i")

    fun plain(w: String) = MARKS.replace(w.replace('ي', 'ی').replace('ك', 'ک').replace('ۀ', 'ه').replace('ة', 'ه').replace('أ', 'ا').replace('إ', 'ا').replace('ؤ', 'و'), "")
  }
}

/** The sounds that the letters of a word allow, as a pattern; null for a word with a letter it does not know. */
object Spelling {
  private val CONSONANTS = ("ب b,پ p,ت t,ط t,ث s,س s,ص s,ج j,چ C,ح h,خ x,د d,ذ z,ز z,ض z,ظ z,ر r,ژ Z,ش S,غ q,ق q,ف f,ک k,گ g,ل l,م m,ن n")
    .split(',').associate { it[0] to it.substring(2) }
  private const val V = "[aeo]?"

  fun fits(word: String): String? {
    data class Letter(val ch: Char, val first: Boolean, val last: Boolean, val part: Int)
    val letters = word.split('\u200c').flatMapIndexed { j, part -> part.mapIndexed { i, ch -> Letter(ch, i == 0, i == part.lastIndex, j) } }
    val out = StringBuilder()
    for ((n, l) in letters.withIndex()) {
      val next = letters.getOrNull(n + 1)?.ch
      val before = letters.getOrNull(n - 1)?.ch
      out.append(
        when (l.ch) {
          in CONSONANTS.keys -> CONSONANTS.getValue(l.ch) + (if (l.first) "" else "{1,2}") + V
          'آ' -> "[?y]?A"
          'ا' -> when {
            l.first && (next == 'ی' || next == 'و') -> "(?:[?y]?[aeo]?)"
            l.first -> if (l.part == 0) "(?:\\??[aeo])" else "(?:[?y]?[aeo])"
            l.last -> "(?:A|an)"
            else -> "A"
          }
          'و' -> if (before == 'خ') "(?:v{1,2}$V|u|o|ow|)" else "(?:v{1,2}$V|u|o|ow|uv$V)"
          'ی' -> if (l.last) "(?:y{1,2}$V|i|ey|ay|iy$V|A)" else "(?:y{1,2}$V|i|ey|ay|iy$V)"
          'ه' -> if (l.last) "(?:h|e|a|eh|ah)" else "(?:h{1,2}$V)"
          'ع' -> "\\?{0,2}$V"
          'ئ', 'ء' -> "[?y]?$V"
          'ٔ' -> "(?:ye)?"
          else -> return null
        }
      )
    }
    return out.toString()
  }
}
