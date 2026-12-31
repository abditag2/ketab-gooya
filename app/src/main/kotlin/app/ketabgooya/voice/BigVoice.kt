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
class BigVoice(dir: File, private val front: FrontEnd, threads: Int) : Narrator {
  private val net = Onnx.session(File(dir, "big_voice.onnx"), threads)
  private val sound = Onnx.session(File(dir, "big_sound.onnx"), threads)
  private val pieces = BytePieces(File(dir, "big_tokens.txt"))
  private val lead = File(dir, "big_lead.txt").readLines().let { l -> Lead(l[0], l.drop(1).map { it.split(",").map(String::toInt).toIntArray() }) }
  private val random = Random(7)
  private val alone = Any()
  private var closed = false

  override fun speak(text: String, before: String, after: String) = say(front.marked(text, before, after))

  override fun read(marked: String) = say(marked)

  override fun word(written: String, signs: List<Int>) = synchronized(alone) { if (closed) FloatArray(0) else say(Marks.write(written, signs)) }

  private fun say(marked: String): FloatArray {
    if (marked.none { it.isLetterOrDigit() }) return FloatArray(0)
    if (frames(marked) >= SHORT) return sound(tokens(marked))
    // A word or two alone may come out as a rumble or as silence. It is said again until there is a voice, at last going on from a sentence of the narrator, which
    // helps most and takes longest.
    var best = FloatArray(0)
    var most = -1
    for (i in 1..TRIES) {
      val x = sound(tokens(marked, after = i > ALONE))
      val heights = Pitch.of(x)
      val hers = heights.count { it in HERS }
      if (hers > most) {
        best = x
        most = hers
      }
      if (hers >= 3 + marked.count { it.isLetter() } && heights.sorted()[heights.size / 2] in HERS) break
    }
    return best
  }

  private fun sound(tokens: Array<IntArray>): FloatArray {
    val n = tokens[0].size
    val speech = ROOM * FRAME - KEPT
    return Onnx.longs(LongArray(LAYERS * n) { tokens[it / n][it % n].toLong() }, 1, LAYERS.toLong(), n.toLong()).use { x ->
      sound.run(mapOf("sound" to x)).use { Silence.trim(Voice.level(Silence.rumble((it.get(0) as OnnxTensor).toFloats().let { y -> y.copyOfRange(speech, y.size) })), PAUSE) }
    }
  }

  /** A sentence as the narrator said it: its text and its sounds, layer by layer. */
  private class Lead(val text: String, val sound: List<IntArray>)

  /**
   * The sounds of [text], with the quiet room before them in which the narrator began [lead]; without it the voice comes in in the middle of the first
   * letter. [after]: they go on from the whole of [lead].
   */
  private fun tokens(text: String, after: Boolean = false): Array<IntArray> {
    val n = frames(text)
    val first = if (after) lead.sound[0].size else ROOM
    val ids = pieces.of(if (after) "<|denoise|>$HEAD" else HEAD) + pieces.of("<|text_start|>${if (after) lead.text + " " else ""}$text<|text_end|>")
    val x = Array(LAYERS) { IntArray(n) { EMPTY } }
    var left = LAYERS * n
    Onnx.longs(LongArray(ids.size) { ids[it].toLong() }, 1, ids.size.toLong()).use { words ->
      for (round in 0 until ROUNDS) {
        val all = first + n
        val flat = LongArray(LAYERS * all) { val k = it % all; (if (k < first) lead.sound[it / all][k] else x[it / all][k - first]).toLong() }
        val (pick, sure) = Onnx.longs(flat, 1, LAYERS.toLong(), all.toLong()).use { s ->
          net.run(mapOf("text" to words, "sound" to s)).use { r -> r.tensor("pick").longBuffer.let { b -> LongArray(b.remaining()).also { b.get(it) } } to r.tensor("sure").toFloats() }
        }
        val many = if (round == ROUNDS - 1) left else minOf(left, ceil(LAYERS * n * (share(round + 1) - share(round))).toInt())
        // The first of the eight layers first, and some chance: without it the voice is flat.
        val order = DoubleArray(LAYERS * n) { i -> sure[i / n * all + first + i % n] / 5.0 - i / n - ln(-ln(random.nextDouble() + 1e-10) + 1e-10) }
        order.indices.filter { x[it / n][it % n] == EMPTY }.sortedByDescending { order[it] }.take(many).forEach { x[it / n][it % n] = pick[it / n * all + first + it % n].toInt() }
        left -= many
      }
    }
    return Array(LAYERS) { lead.sound[it].copyOf(ROOM) + x[it] }
  }

  override fun close() = synchronized(alone) {
    closed = true
    net.close()
    sound.close()
    front.close()
  }

  companion object {
    private const val LAYERS = 8
    private const val EMPTY = 1024
    private const val ROUNDS = 8
    private const val FRAME = 960  // samples
    private const val ROOM = 4  // frames of the quiet room before the narrator speaks; with 8 a stray word may come first
    private const val KEPT = 720  // samples of it that are heard
    private const val PACE = 0.55  // [weight] in a frame of 40 ms, as the narrator read
    private const val SHORT = 50  // frames, 2 seconds: the narrator's lessons had few texts as short
    private const val TRIES = 5
    private const val ALONE = 2  // of them
    private val HERS = 130.0..250.0  // Hz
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
