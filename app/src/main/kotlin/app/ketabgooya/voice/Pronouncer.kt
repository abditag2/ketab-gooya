package app.ketabgooya.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import app.ketabgooya.voice.Onnx.tensor
import app.ketabgooya.voice.Onnx.toFloats
import java.io.File

/**
 * Written Persian to phonemes with the short vowels and ezafes that the script leaves out (Homo-GE2PE, a ByT5 model).
 * The result uses `a A e o i u S C j Z q x ?` and marks an ezafe with `-e` or `-ye`.
 */
class Pronouncer(dir: File, threads: Int) : AutoCloseable {
  private val encoder = Onnx.session(File(dir, "g2p_encoder.onnx"), threads)
  private val decoder = Onnx.session(File(dir, "g2p_decoder.onnx"), threads)

  /**
   * The clauses of one sentence, normalised and without punctuation. The model knows whole sentences; a clause of a word
   * or two can make it stutter (`ne na ne na`), which shows in the number of words. Then the clause is taken from the
   * answer for the whole sentence, or for a sentence made around it.
   */
  fun phonemes(clauses: List<String>): List<String> {
    val written = clauses.map(::words)
    val whole by lazy { if (clauses.size > 1) read(clauses.joinToString(" "), written.sumOf { it.size }) else null }
    var at = 0
    return written.map { w ->
      val from = at
      at += w.size
      val said = w.singleOrNull()?.let { LETTERS[it] }?.let(::listOf) ?: read(w.joinToString(" "), w.size, w.sumOf { x -> x.count { it == HALF_SPACE } }) ?: whole?.subList(from, at) ?: inSentence(w)
      (if (said.size == w.size) said.mapIndexed { i, p -> LETTERS[w[i]] ?: p } else said).joinToString(" ").replace(LAST_EZAFE, "")
    }
  }

  private fun inSentence(w: List<String>): List<String> {
    val text = w.joinToString(" ")
    val said = words(say("$CARRIER $text")).drop(words(CARRIER).size)
    return if (said.size >= w.size && w.none { HALF_SPACE in it }) said.take(w.size) else words(once(say(text), w.size))  // it may go on and repeat itself
  }

  /** Null if the answer does not have [count] words, or up to [more]: a word with half-spaces may be answered as two. */
  private fun read(text: String, count: Int, more: Int = 0): List<String>? = words(say(text)).takeIf { it.size in count..count + more }

  private fun words(s: String) = s.split(SPACES).filter { it.isNotEmpty() }

  private fun say(clause: String): String {
    val ids = PersianPhonemeMapper.byt5Encode(clause)
    val out = ArrayList<Int>()
    Onnx.longs(ids, 1, ids.size.toLong()).use { input ->
      encoder.run(mapOf("input_ids" to input)).use { encoded ->
        val cross = (0 until LAYERS).flatMap { listOf("cross_key_$it", "cross_value_$it") }.associateWith { encoded.tensor(it) }
        val empty = Onnx.floats(FloatArray(0), 1, HEADS, 0, HEAD_DIM)
        var past: Map<String, OnnxTensor> = NAMES.associate { "past_$it" to empty }
        var previous: OrtSession.Result? = null
        try {
          var token = 0L
          val limit = clause.length * 3 + 16
          while (out.size < limit) {
            val result = Onnx.longs(longArrayOf(token), 1, 1).use { t -> decoder.run(cross + past + ("token" to t)) }
            previous?.close()
            previous = result
            val logits = result.tensor("logits").toFloats()
            token = logits.indices.maxBy { logits[it] }.toLong()
            if (token == 1L) break
            out += token.toInt()
            past = NAMES.associate { "past_$it" to result.tensor("present_$it") }
          }
        } finally {
          previous?.close()
          empty.close()
        }
      }
    }
    return toRepr1(PersianPhonemeMapper.byt5Decode(out))
  }

  override fun close() {
    encoder.close()
    decoder.close()
  }

  companion object {
    private const val CARRIER = "او گفت که"
    private const val HALF_SPACE = '\u200c'
    private val SPACES = Regex("\\s+")
    private val LAST_EZAFE = Regex("-y?e$")
    private val LETTERS = "ا ?alef,ب be,پ pe,ت te,ث se,ج jim,چ Ce,ح he,خ xe,د dAl,ذ zAl,ر re,ز ze,ژ Ze,س sin,ش Sin,ص sAd,ض zAd,ط tA,ظ zA,ع ?eyn,غ qeyn,ف fe,ق qAf,ک kAf,گ gAf,ل lAm,م mim,ن nun,ه he,ی ye"
      .split(',').associate { it.substringBefore(' ') to it.substringAfter(' ') }
    private const val LAYERS = 2
    private const val HEADS = 6L
    private const val HEAD_DIM = 64L
    private val NAMES = (0 until LAYERS).flatMap { listOf("key_$it", "value_$it") }
    private val MAP = mapOf('/' to 'a', 'a' to 'A', '@' to '?', '$' to 'S', 'c' to 'C', ';' to 'Z')
    private val EZAFE = Regex("(ye|e)1$")

    /** Now and then the model says the words of a short clause again (`Sab ke Sod Sod ke Sod`): what comes after [words] words and only repeats goes. */
    fun once(phonemes: String, words: Int): String {
      val all = phonemes.split(' ')
      val first = all.take(words)
      return if (all.size > words && all.drop(words).all { it in first }) first.joinToString(" ") else phonemes
    }

    /** The model's own alphabet to ours; its ezafe mark is a `1` after the vowel. */
    fun toRepr1(s: String): String = s.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
      val w = word.map { MAP[it] ?: it }.joinToString("")
      EZAFE.replace(w) { "-" + it.groupValues[1] }.replace("1", "").removePrefix("-")
    }
  }
}
