package app.ketabgooya.voice

import app.ketabgooya.voice.Onnx.tensor
import app.ketabgooya.voice.Onnx.toFloats
import java.io.File
import kotlin.math.exp

/**
 * Written Persian to phonemes with the short vowels, ezafes and doubled letters that the script leaves out. The model
 * (ketab-voice, `signs.py`) understands the whole paragraph and gives every letter one of 24 signs: silent, said or said
 * twice, and the vowel after it. The phonemes are `a A e o i u S C j Z q x ?`; an ezafe is `-e` or `-ye`.
 */
class Reader(dir: File, threads: Int) : AutoCloseable {
  /** A written word and how it is said. */
  data class Word(val written: String, val said: String)

  /** One reader, or two that are asked together: they doubt at different places, and the mean of their odds is right more often than either. */
  private val models = listOf("reader", "reader2").filter { it == "reader" || File(dir, "$it.onnx").exists() }
    .map { Onnx.session(File(dir, "$it.onnx"), threads) to WordPieces(File(dir, "${it}_tokens.txt")) }
  private val lists = WordLists(File(dir, "reader_words.txt"))

  /**
   * The clauses of [printed], which has gone through [StandardText]. [before] and [after] are what stands around it in the paragraph. The words in [known]
   * are said with those signs ([Readings.settle]).
   */
  fun clauses(printed: String, before: String = "", after: String = "", known: Map<String, List<Int>> = emptyMap()): List<List<Word>> {
    val (text, signs) = settled(printed, before, after, known)
    val out = mutableListOf(mutableListOf<Word>())
    var from = 0
    for (i in 0..text.length) {
      if (i < text.length && text[i] !in ENDS) continue
      val at = (from until i).filter { text[it] in SOUNDS }
      if (at.isNotEmpty()) out.last() += Word(text.substring(from, i), said(at.map { text[it] }, at.map { signs[it] }))
      if (i < text.length && text[i] != ' ' && out.last().isNotEmpty()) out += mutableListOf<Word>()
      from = i + 1
    }
    return out.filter { it.isNotEmpty() }
  }

  /** [printed] with its vowels, doubled letters and ezafes written in ([Marks]), and all its punctuation. The same reading as [clauses]. */
  fun marked(printed: String, before: String = "", after: String = "", known: Map<String, List<Int>> = emptyMap()): String {
    val (text, signs) = settled(printed, before, after, known)
    val out = StringBuilder()
    var from = 0
    for (i in 0..text.length) {
      if (i < text.length && text[i] !in ENDS) continue
      val mark = text.substring(i).trimStart().firstOrNull()?.let { it in ENDS && it !in "«(-" } ?: (after.trimStart().firstOrNull()?.let { it in ENDS } ?: true)
      out.append(Marks.write(text.substring(from, i), (from until i).filter { text[it] in SOUNDS }.map { signs[it] }, ezafe = !mark))
      if (i < text.length) out.append(text[i])
      from = i + 1
    }
    return out.toString()
  }

  /** The text as it is read, and the sign of each of its characters. */
  private fun settled(printed: String, before: String, after: String, known: Map<String, List<Int>>): Pair<String, IntArray> {
    val text = lists.apart(printed, known.keys)
    val start = if (before.isEmpty()) "" else "$before "
    val whole = start + text + if (after.isEmpty()) "" else " $after"
    val odds = odds(whole)
    val signs = signs(whole, odds)
    if (known.isNotEmpty()) for (at in parts(whole)) {
      val reading = known[name(whole, at)] ?: continue
      Readings.settle(reading, Readings.joined(whole, at.last())) { k, s -> odds[at[k] * SIGNS + s] }.forEachIndexed { k, s -> signs[at[k]] = s }
    }
    return text to signs.copyOfRange(start.length, start.length + text.length)
  }

  /** The likeliest sign of every character; rare words are looked up in the [lists]. */
  private fun signs(text: String, odds: FloatArray): IntArray {
    val signs = IntArray(text.length) { i -> (0 until SIGNS).maxBy { odds[i * SIGNS + it] } }
    var from = 0
    while (from < text.length) {
      val to = text.indexOf(' ', from).let { if (it < 0) text.length else it }
      val at = (from until to).filter { WordLists.isLetter(text[it]) }
      val word = String(CharArray(at.size) { WordLists.fold(text[at[it]]) })
      lists.better(word, IntArray(at.size) { signs[at[it]] }) { letter, sign -> odds[at[letter] * SIGNS + sign] }.forEachIndexed { k, sign -> signs[at[k]] = sign }
      if (HAM in text.substring(from, to) && at.size > 2 && text.substring(0, to).trimEnd('.', '،', '؛', ':', '!', '؟', '»', '…').endsWith(HAM) && signs[at[at.size - 2]] % 8 == 3)
        signs[at[at.size - 2]]--  // نوشته‌م is neveStam
      from = to + 1
    }
    return signs
  }

  /** The odds of the letters of [word] where it first stands in [text], as shares of one and without the ezafe; null if it is not there. */
  fun odds(text: String, word: String): List<DoubleArray>? {
    val at = parts(text).find { name(text, it) == word } ?: return null
    val odds = odds(text)
    val shares = at.map { i ->
      val top = (0 until SIGNS).maxOf { odds[i * SIGNS + it] }
      val p = DoubleArray(SIGNS) { exp((odds[i * SIGNS + it] - top).toDouble()) }
      val sum = p.sum()
      DoubleArray(SIGNS) { p[it] / sum }
    }
    return Readings.bare(word, shares, Readings.joined(text, at.last()))
  }

  /** The ways to say [word] that the lists have, without the ezafe; [signs]: the likeliest ones, which give the endings. */
  fun listed(word: String, signs: List<Int>): List<List<Int>> = lists.options(word, signs.toIntArray()).map { f -> f.mapIndexed { i, s -> if (i == f.lastIndex) Readings.bare(word[i], s) else s } }.distinct()

  /** Whether [word] is two words that have lost the space between them. */
  fun isJoined(word: String) = lists.apart(word) != word

  /** The places of the letters of every word. What a half space joins counts as words of their own, so that a name is found before its endings too. */
  private fun parts(text: String): List<List<Int>> {
    val out = mutableListOf(mutableListOf<Int>())
    text.forEachIndexed { i, c -> if (c in SOUNDS) out.last() += i else if ((c in ENDS || c == '\u200c') && out.last().isNotEmpty()) out += mutableListOf<Int>() }
    return out.filter { it.isNotEmpty() }
  }

  private fun name(text: String, at: List<Int>) = Readings.letters(text.substring(at.first(), at.last() + 1))

  /** For every character the odds of its signs, as logarithms. */
  private fun odds(text: String): FloatArray {
    val bytes = ArrayList<Long>()
    val letter = ArrayList<Long>()
    text.forEachIndexed { i, c ->
      for (b in c.toString().toByteArray()) {
        bytes += (b.toLong() and 0xFF) + 3
        letter += i.toLong()
      }
    }
    return models.map { (model, pieces) ->
      val (ids, piece) = pieces.of(text)
      val feed = mapOf("bytes" to bytes.toLongArray(), "letter" to letter.toLongArray(), "pieces" to ids, "piece" to piece).mapValues { (_, v) -> Onnx.longs(v, 1, v.size.toLong()) }
      try {
        model.run(feed).use { it.tensor("odds").toFloats() }
      } finally {
        feed.values.forEach { it.close() }
      }
    }.reduce { a, b -> FloatArray(a.size) { (a[it] + b[it]) / 2 } }
  }

  override fun close() = models.forEach { (model, _) -> model.close() }

  companion object {
    const val SIGNS = 24
    private const val ENDS = " .،؛:!؟…«»()-"
    val VOWELS = listOf("", "A", "a", "e", "i", "o", "u", "ye")
    private const val HAM = "ه\u200cم"
    private const val YE = 7  // an ezafe whose ye is not written: خانه (xAne-ye)
    val SOUNDS = ("ا?,آ?,أ?,إ?,ء?,ئ?,ؤ?,ع?,بb,پp,تt,طt,ثs,سs,صs,جj,چC,حh,هh,خx,دd,ذz,زz,ضz,ظz,رr,ژZ,شS,غq,قq,فf,کk,گg,لl,مm,نn,وv,یy").split(',').associate { it[0] to it[1] }
    private val OWN = mapOf('ه' to "e", 'ا' to "A", 'آ' to "A", 'و' to "o", 'ی' to "i")  // the vowel that a silent letter had before its ezafe
    private val NAMES = "ا ?alef,ب be,پ pe,ت te,ث se,ج jim,چ Ce,ح he,خ xe,د dAl,ذ zAl,ر re,ز ze,ژ Ze,س sin,ش Sin,ص sAd,ض zAd,ط tA,ظ zA,ع ?eyn,غ qeyn,ف fe,ق qAf,ک kAf,گ gAf,ل lAm,م mim,ن nun,ه he,ی ye"
      .split(',').associate { it[0] to it.substring(2) }

    fun said(letters: List<Char>, signs: List<Int>): String {
      if (letters.size == 1) NAMES[letters[0]]?.let { return it }
      if (letters == listOf('و') && VOWELS[signs[0] % 8] == "o") return "?o"
      val out = StringBuilder()
      letters.forEachIndexed { i, c ->
        val times = signs[i] / 8
        val vowel = signs[i] % 8
        val v = VOWELS[vowel]
        val last = i > 0 && i == letters.lastIndex
        val s = SOUNDS.getValue(c).toString().repeat(times)
        out.append(
          when {
            vowel == YE -> if (times == 0) OWN[c].orEmpty() + "-ye" else "$s-e"
            last && times > 0 && v == "e" -> if (c == 'ی' && (letters[i - 1] in "اآو" || letters[i - 1] == 'ه' && signs[i - 1] / 8 == 0)) "-ye" else "$s-e"
            last && c == 'ا' && v == "a" -> s + "an"  // حتماً, also without its sign
            else -> s + v
          }
        )
      }
      return out.toString()
    }
  }
}

/**
 * The word pieces of the language model inside the reader. TookaBERT's list goes on, after an empty line, with its joints (a BPE): the neighbours that come first there are joined first. FaBERT's
 * has no joints: the longest piece that fits is cut off the word, then off what is left of it.
 */
class WordPieces(file: File) {
  private val ids = HashMap<String, Int>(100_000)
  private val order = HashMap<String, Int>(100_000)

  init {
    file.useLines { lines ->
      var merges = false
      for (line in lines) if (line.isEmpty()) merges = true else if (merges) order[line] = order.size else ids[line] = ids.size
    }
  }

  /** The numbers of the pieces of [text], and for every character the piece it is in. */
  fun of(text: String) = if (order.isEmpty()) cut(text) else joined(text)

  /** Every mark stands alone; inside a word the half space is the letter ڸ, and a piece that does not begin it has ## before it. */
  private fun cut(text: String): Pair<LongArray, LongArray> {
    val out = arrayListOf(ids.getValue("[CLS]").toLong())
    val piece = LongArray(text.length)
    var from = 0
    while (from < text.length) {
      var to = from + 1
      if (text[from].isWhitespace()) { from = to; continue }
      if (!isMark(text[from])) while (to < text.length && !text[to].isWhitespace() && !isMark(text[to])) to++
      val word = text.substring(from, to).replace('\u200c', 'ڸ')
      val ends = ArrayList<Int>()
      while ((ends.lastOrNull() ?: 0) < word.length) {
        val a = ends.lastOrNull() ?: 0
        ends += (word.length downTo a + 1).firstOrNull { b -> part(word, a, b) in ids } ?: break
      }
      val whole = ends.lastOrNull() == word.length  // else the list has no piece for some letter, and the word is one unknown piece
      var a = 0
      for (b in if (whole) ends else listOf(word.length)) {
        for (i in a until b) piece[from + i] = out.size.toLong()
        out += ids.getValue(if (whole) part(word, a, b) else "[UNK]").toLong()
        a = b
      }
      from = to
    }
    out += ids.getValue("[SEP]").toLong()
    return out.toLongArray() to piece
  }

  private fun part(word: String, a: Int, b: Int) = (if (a > 0) "##" else "") + word.substring(a, b)

  private fun isMark(c: Char) = c in '!'..'/' || c in ':'..'@' || c in '['..'`' || c in '{'..'~' || c.category.code.startsWith("P")

  private fun joined(text: String): Pair<LongArray, LongArray> {
    val out = arrayListOf(START)
    val piece = LongArray(text.length)
    var from = 0
    while (from < text.length) {
      var to = from + 1
      while (to < text.length && text[to] != ' ') to++
      val space = text[from] == ' '
      val at = ArrayList<Int>()  // the character that each sign of the word comes from; the space before a word is a part of it
      val signs = ArrayList<String>()
      if (!space) { signs += SPACE; at += -1 }
      for (i in from until to) {
        val s = when (text[i]) { ' ' -> SPACE; '…' -> "..."; 'ؤ' -> "و"; 'أ', 'إ' -> "ا"; else -> text[i].toString() }
        for (c in s) { signs += c.toString(); at += i }
      }
      join(signs)
      var k = 0
      for (s in signs) {
        for (n in s.indices) at[k++].let { if (it >= 0) piece[it] = out.size.toLong() }
        out += (ids[s] ?: UNKNOWN).toLong()
      }
      from = to
    }
    out += END
    return out.toLongArray() to piece
  }

  private fun join(signs: ArrayList<String>) {
    while (true) {
      val best = (0 until signs.lastIndex).minByOrNull { order["${signs[it]} ${signs[it + 1]}"] ?: Int.MAX_VALUE } ?: return
      if ("${signs[best]} ${signs[best + 1]}" !in order) return
      signs[best] += signs.removeAt(best + 1)
    }
  }

  private companion object {
    const val SPACE = "▁"
    const val UNKNOWN = 1
    const val START = 2L
    const val END = 3L
  }
}
