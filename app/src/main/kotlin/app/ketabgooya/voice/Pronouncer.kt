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

  /** [clause] is normalised text without punctuation. */
  fun phonemes(clause: String): String {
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
    private const val LAYERS = 2
    private const val HEADS = 6L
    private const val HEAD_DIM = 64L
    private val NAMES = (0 until LAYERS).flatMap { listOf("key_$it", "value_$it") }
    private val MAP = mapOf('/' to 'a', 'a' to 'A', '@' to '?', '$' to 'S', 'c' to 'C', ';' to 'Z')
    private val EZAFE = Regex("(ye|e)1$")

    /** The model's own alphabet to ours; its ezafe mark is a `1` after the vowel. */
    fun toRepr1(s: String): String = s.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
      val w = word.map { MAP[it] ?: it }.joinToString("")
      EZAFE.replace(w) { "-" + it.groupValues[1] }.replace("1", "").removePrefix("-")
    }
  }
}
