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
import kotlin.math.max
import kotlin.math.min

/**
 * The voice that says exactly what is written: OmniVoice (CC BY-NC 4.0, non-commercial), taught on one Persian narrator (Mana-TTS, CC0) to obey the
 * vowels and ezafes that [Marks] writes into the text. It begins with silence of the right length and fills it in a few rounds, the surest sounds first.
 * With `ear.onnx` in the same folder it listens to every sentence ([Ear]) and says the words again that came out wrong.
 */
class BigVoice(dir: File, override val front: FrontEnd, threads: Int) : Narrator {
  private val net = Onnx.session(File(dir, "big_voice.onnx"), threads)
  private val sound = Onnx.session(File(dir, "big_sound.onnx"), threads)
  private val pieces = BytePieces(File(dir, "big_tokens.txt"))
  private val lead = File(dir, "big_lead.txt").readLines().let { l -> Lead(l[0], l.drop(1).map { it.split(",").map(String::toInt).toIntArray() }) }
  private val room = lead.sound.map { it.copyOf(ROOM) }  // the quiet before the narrator begins; without it the voice comes in in the middle of the first letter
  private val ear = File(dir, "ear.onnx").takeIf { it.exists() }?.let { Ear(it, threads) }
  private val random = Random(7)
  private val alone = Any()
  private var closed = false

  override fun speak(text: String, before: String, after: String): FloatArray {
    val marked = front.marked(text, before, after)
    val take = say(marked) ?: return FloatArray(0)
    return finished(if (ear == null || marked.any(::latin)) take else checked(take, marked, ear, Ear.words(front.clauses(text, before, after, together = true))))  // it knows Persian only
  }

  override fun word(written: String, signs: List<Int>) = synchronized(alone) { (if (closed) null else say(Marks.write(written, signs)))?.let(::finished) ?: FloatArray(0) }

  private fun say(marked: String): Take? {
    if (marked.none { it.isLetterOrDigit() }) return null
    if (frames(marked) >= SHORT) return take(sounds(marked))
    // A word or two alone may come out as a rumble or as silence. It is said again until there is a voice, at last going on from a sentence of the narrator, which
    // helps most and takes longest.
    var best: Take? = null
    var most = -1
    for (i in 1..TRIES) {
      val take = take(sounds(marked, after = i > ALONE))
      val heights = Pitch.of(finished(take))
      val hers = heights.count { it in HERS }
      if (hers > most) {
        best = take
        most = hers
      }
      if (hers >= 3 + marked.count { it.isLetter() } && heights.sorted()[heights.size / 2] in HERS) break
    }
    return best
  }

  /** [take], with every word that the [ear] finds wrong said again between what stands around it. */
  private fun checked(take: Take, marked: String, ear: Ear, words: List<String>): Take =
    if (words.isEmpty()) take else Ear.mended(take, ear.hear(take.speech, words), words, marked.split(' '), EMPTY, { x, text -> x.also { fill(it, head(text), text, room, AGAIN) } }, ::speech, ear::hear)

  private fun take(sounds: List<IntArray>) = Take(sounds, speech(sounds, 0, sounds[0].size))

  /** How the frames [from] until [to] of [sounds] sound, the same as in the whole sentence. With the first of them comes the quiet before it. */
  private fun speech(sounds: List<IntArray>, from: Int, to: Int): FloatArray {
    val first = max(-ROOM, from - Take.WIDE)  // the frames of the quiet room are those before 0
    val n = min(sounds[0].size, to + Take.WIDE) - first
    val flat = LongArray(LAYERS * n) { val k = first + it % n; (if (k < 0) room[it / n][ROOM + k] else sounds[it / n][k]).toLong() }
    return Onnx.longs(flat, 1, LAYERS.toLong(), n.toLong()).use { x ->
      sound.run(mapOf("sound" to x)).use { r -> (r.get(0) as OnnxTensor).toFloats().copyOfRange((if (from == 0) -Take.QUIET else from * Take.FRAME) - first * Take.FRAME, (to - first) * Take.FRAME) }
    }
  }

  private fun finished(take: Take) = Silence.trim(Voice.level(Silence.rumble(take.speech)), PAUSE)

  /** A sentence as the narrator said it: its text and its sounds, layer by layer. */
  private class Lead(val text: String, val sound: List<IntArray>)

  /** The sounds of [text]. [after]: they go on from the whole of [lead]. */
  private fun sounds(text: String, after: Boolean = false): List<IntArray> {
    val x = List(LAYERS) { IntArray(frames(text)) { EMPTY } }
    if (after) "${lead.text} $text".let { fill(x, "<|denoise|>${head(it)}", it, lead.sound, ROUNDS) } else fill(x, head(text), text, room, ROUNDS)
    return x
  }

  /** Fills the empty places of [x], the sounds of [text], the surest first. [before]: what was heard before them. */
  private fun fill(x: List<IntArray>, head: String, text: String, before: List<IntArray>, rounds: Int) {
    val n = x[0].size
    val first = before[0].size
    val all = first + n
    val ids = pieces.of(head) + pieces.of("<|text_start|>$text<|text_end|>")
    val empty = x.sumOf { l -> l.count { it == EMPTY } }
    var left = empty
    Onnx.longs(LongArray(ids.size) { ids[it].toLong() }, 1, ids.size.toLong()).use { words ->
      for (round in 0 until rounds) {
        val flat = LongArray(LAYERS * all) { val k = it % all; (if (k < first) before[it / all][k] else x[it / all][k - first]).toLong() }
        val (pick, sure) = Onnx.longs(flat, 1, LAYERS.toLong(), all.toLong()).use { s ->
          net.run(mapOf("text" to words, "sound" to s)).use { r -> r.tensor("pick").longBuffer.let { b -> LongArray(b.remaining()).also { b.get(it) } } to r.tensor("sure").toFloats() }
        }
        val many = if (round == rounds - 1) left else minOf(left, ceil(empty * (share(round + 1, rounds) - share(round, rounds))).toInt())
        // The first of the eight layers first, and some chance: without it the voice is flat.
        val order = DoubleArray(LAYERS * n) { i -> sure[i / n * all + first + i % n] / 5.0 - i / n - ln(-ln(random.nextDouble() + 1e-10) + 1e-10) }
        order.indices.filter { x[it / n][it % n] == EMPTY }.sortedByDescending { order[it] }.take(many).forEach { x[it / n][it % n] = pick[it / n * all + first + it % n].toInt() }
        left -= many
      }
    }
  }

  override fun close() = synchronized(alone) {
    closed = true
    net.close()
    sound.close()
    ear?.close()
    front.close()
  }

  companion object {
    private const val LAYERS = 8
    private const val EMPTY = 1024
    private const val ROUNDS = 8
    private const val AGAIN = 2  // rounds for a word that is said again
    private const val ROOM = 4  // frames of the quiet room before the narrator speaks; with 8 a stray word may come first
    private const val PACE = 0.55  // [weight] in a frame of 40 ms, as the narrator read
    private const val SHORT = 50  // frames, 2 seconds: the narrator's lessons had few texts as short
    private const val TRIES = 5
    private const val ALONE = 2  // of them
    private val HERS = 130.0..250.0  // Hz
    private const val PAUSE = 45  // hundredths of a second: at a comma it may be silent this long; 97 of 100 commas of a narrator are shorter

    private fun share(round: Int, rounds: Int) = (round.toDouble() / rounds).let { 0.1 * it / (1 - 0.9 * it) }

    /** How long the speech will be, in frames; short texts get a little more. */
    fun frames(text: String): Int = (weight(text) / PACE).let { if (it >= 50) it else 50 * cbrt(it / 50) }.toInt().coerceAtLeast(1)

    /** What the voice reads before [text]. Told that an English sentence is Persian, it says one word in twelve wrong; told that it is English, one in sixty. */
    fun head(text: String) = "<|lang_start|>${if (text.any(::latin) && text.none { it in '\u0600'..'\u06FF' && it.isLetter() }) "en" else "fa"}<|lang_end|><|instruct_start|>None<|instruct_end|>"

    private fun latin(c: Char) = c in 'a'..'z' || c in 'A'..'Z'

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

/** A sentence in the two forms of the voice: its [sounds], 8 layers of numbers, 25 frames a second, and how they sound: a moment of quiet, then the frames. */
internal class Take(val sounds: List<IntArray>, val speech: FloatArray) {
  companion object {
    const val FRAME = 960  // samples
    const val QUIET = 720  // samples
    const val WIDE = 15  // so many frames to each side change how a frame sounds

    fun start(frame: Int) = QUIET + frame * FRAME
  }
}
