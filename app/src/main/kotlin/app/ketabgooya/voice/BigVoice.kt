package app.ketabgooya.voice

import ai.onnxruntime.OnnxTensor
import app.ketabgooya.voice.Onnx.tensor
import app.ketabgooya.voice.Onnx.toFloats
import java.io.File
import java.text.Normalizer
import java.util.Random
import kotlin.math.ceil
import kotlin.math.cbrt
import kotlin.math.ln

/**
 * The voice that says exactly what is written: OmniVoice (CC BY-NC 4.0, non-commercial), taught on one Persian narrator (Mana-TTS, CC0) to obey the
 * vowels and ezafes that [Marks] writes into the text. It begins with silence of the right length and fills it in a few rounds, the surest sounds first.
 */
class BigVoice(dir: File, private val front: FrontEnd, threads: Int) : AutoCloseable {
  private val net = Onnx.session(File(dir, "big_voice.onnx"), threads)
  private val sound = Onnx.session(File(dir, "big_sound.onnx"), threads)
  private val pieces = BytePieces(File(dir, "big_tokens.txt"))
  private val random = Random(7)

  /** Says one utterance as 24 kHz mono samples. [before] and [after]: what stands around it in its paragraph. */
  fun speak(text: String, before: String = "", after: String = ""): FloatArray {
    val marked = front.marked(text, before, after)
    if (marked.none { it.isLetterOrDigit() }) return FloatArray(0)
    val tokens = tokens(marked)
    return LongArray(LAYERS * tokens[0].size) { tokens[it / tokens[0].size][it % tokens[0].size].toLong() }.let { flat ->
      Onnx.longs(flat, 1, LAYERS.toLong(), tokens[0].size.toLong()).use { x -> sound.run(mapOf("sound" to x)).use { Silence.trim(Voice.level((it.get(0) as OnnxTensor).toFloats()), PAUSE) } }
    }
  }

  private fun tokens(text: String): Array<IntArray> {
    val n = frames(text)
    val ids = pieces.of(HEAD) + pieces.of("<|text_start|>$text<|text_end|>")
    val x = Array(LAYERS) { IntArray(n) { EMPTY } }
    var left = LAYERS * n
    Onnx.longs(LongArray(ids.size) { ids[it].toLong() }, 1, ids.size.toLong()).use { words ->
      for (round in 0 until ROUNDS) {
        val flat = LongArray(LAYERS * n) { x[it / n][it % n].toLong() }
        val (pick, sure) = Onnx.longs(flat, 1, LAYERS.toLong(), n.toLong()).use { s ->
          net.run(mapOf("text" to words, "sound" to s)).use { r -> r.tensor("pick").longBuffer.let { b -> LongArray(b.remaining()).also { b.get(it) } } to r.tensor("sure").toFloats() }
        }
        val many = if (round == ROUNDS - 1) left else minOf(left, ceil(LAYERS * n * (share(round + 1) - share(round))).toInt())
        // The first of the eight layers first, and some chance: without it the voice is flat.
        val order = DoubleArray(LAYERS * n) { i -> sure[i] / 5.0 - i / n - ln(-ln(random.nextDouble() + 1e-10) + 1e-10) }
        flat.indices.filter { flat[it] == EMPTY.toLong() }.sortedByDescending { order[it] }.take(many).forEach { x[it / n][it % n] = pick[it].toInt() }
        left -= many
      }
    }
    return x
  }

  override fun close() {
    net.close()
    sound.close()
    front.close()
  }

  companion object {
    private const val LAYERS = 8
    private const val EMPTY = 1024
    private const val ROUNDS = 8
    private const val PACE = 0.55  // [weight] in a frame of 40 ms, as the narrator read
    private const val PAUSE = 60  // hundredths of a second: at a comma it may be silent this long
    private const val HEAD = "<|lang_start|>fa<|lang_end|><|instruct_start|>None<|instruct_end|>"

    private fun share(round: Int) = (round.toDouble() / ROUNDS).let { 0.1 * it / (1 - 0.9 * it) }

    /** How long the speech will be, in frames; short texts get a little more. */
    fun frames(text: String): Int = (weight(text) / PACE).let { if (it >= 50) it else 50 * cbrt(it / 50) }.toInt().coerceAtLeast(1)

    fun weight(text: String): Double = text.sumOf { c ->
      when {
        c.isLetter() -> 1.5
        c.isDigit() -> 3.5
        c == ' ' -> 0.2
        c.category.code[0] in "PS" -> 0.5
        else -> 0.0
      }
    }
  }
}

/** The word pieces of the language model inside the voice (Qwen, a BPE over bytes): the neighbours that come first in its list are joined first. */
class BytePieces(file: File) {
  private val ids = HashMap<String, Int>(400_000)
  private val order = HashMap<String, Int>(400_000)

  init {
    file.useLines { lines ->
      var merges = false
      for (line in lines) if (line.isEmpty()) merges = true else if (merges) order[line] = order.size else ids[line] = ids.size
    }
  }

  fun of(text: String): IntArray {
    val out = ArrayList<Int>()
    var from = 0
    for (m in SPECIAL.findAll(text)) {
      plain(text.substring(from, m.range.first), out)
      out += ids.getValue(m.value)
      from = m.range.last + 1
    }
    plain(text.substring(from), out)
    return out.toIntArray()
  }

  private fun plain(text: String, out: MutableList<Int>) {
    for (word in WORDS.findAll(Normalizer.normalize(text, Normalizer.Form.NFC))) {
      val signs = word.value.toByteArray().map { LETTER[it.toInt() and 0xFF].toString() }.toMutableList()
      while (true) {
        val best = (0 until signs.lastIndex).minByOrNull { order["${signs[it]} ${signs[it + 1]}"] ?: Int.MAX_VALUE } ?: break
        if ("${signs[best]} ${signs[best + 1]}" !in order) break
        signs[best] += signs.removeAt(best + 1)
      }
      signs.forEach { out += ids.getValue(it) }
    }
  }

  private companion object {
    val SPECIAL = Regex("<\\|[a-z_]+\\|>")
    val WORDS = Regex("(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\\r\\n\\p{L}\\p{N}]?\\p{L}+|\\p{N}| ?[^\\s\\p{L}\\p{N}]+[\\r\\n]*|\\s*[\\r\\n]+|\\s+(?!\\S)|\\s+")

    /** A visible letter for every byte, as GPT-2 has them. */
    val LETTER = CharArray(256).also { a ->
      var next = 256
      for (b in 0..255) a[b] = if (b in 33..126 || b in 161..172 || b in 174..255) b.toChar() else (next++).toChar()
    }
  }
}
