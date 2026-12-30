package app.ketabgooya.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import app.ketabgooya.voice.Onnx.tensor
import app.ketabgooya.voice.Onnx.toFloats
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * رویا, the voice of the app: pocket-tts-farsi-v2 (CC BY-NC 4.0, non-commercial), a language model over sound that makes
 * 80 ms at a time.
 */
class Voice(dir: File, private val front: FrontEnd, threads: Int) : AutoCloseable {
  private val flow = Onnx.session(File(dir, "pocket_flow.onnx"), threads)
  private val mimi = Onnx.session(File(dir, "pocket_decoder.onnx"), threads)
  private val embeddings = File(dir, "pocket_text.bin").readBytes().let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer() }
  private val project = Onnx.readFloats(File(dir, "pocket_proj.bin"))
  private val bos = Onnx.readFloats(File(dir, "pocket_bos.bin"))
  private val tokenizer = PhonemeTokenizer.load(File(dir, "pocket_tokens.json"))
  private val random = Random(7)
  private val speaker: OrtSession.Result  // the model's memory after hearing the voice sample
  private val alone = Any()
  private var closed = false

  init {
    // The voice copies everything in its sample: silence at the ends, and now and then its words. See docs/MODELS.md before changing it.
    speaker = step(Onnx.readFloats(File(dir, "voice_f.bin")), null, FloatArray(LATENT))
  }

  /** Says one utterance as 24 kHz mono samples. [before] and [after]: what stands around it in its paragraph. */
  fun speak(text: String, before: String = "", after: String = ""): FloatArray {
    val parts = mutableListOf<FloatArray>()
    for (clause in Phrases.join(front.clauses(text, before, after), tokenizer)) {
      Phrases.breaths(clause, tokenizer).forEach { piece ->
        Phrases.cut(piece, tokenizer).forEachIndexed { i, phrase ->
          if (parts.isNotEmpty()) parts += FloatArray(if (i == 0) CLAUSE_GAP else PHRASE_GAP)
          parts += say(phrase)
        }
      }
    }
    return parts.fold(FloatArray(parts.sumOf { it.size }) to 0) { (out, at), p -> p.copyInto(out, at); out to at + p.size }.first
  }

  /**
   * One phrase. Now and then the voice loses the thread and says words that are not there. The phrase is then too long for
   * its text and is made again; of the attempts the shortest is kept.
   */
  private fun say(phrase: String): FloatArray {
    val ids = tokenizer.encode(phrase)
    val limit = ceil((ids.size / 3.0 + 2) * FRAME_RATE).toInt()
    var best = FloatArray(0)
    for (i in 1..TRIES) {
      val x = Silence.trim(sound(generate(ids, limit)))
      if (best.isEmpty() || x.size < best.size) best = x
      if (best.size < longest(phrase) * SAMPLE_RATE) break
    }
    return best
  }

  /** One word alone, in the reader's sounds, for somebody who asks how it is said. Also from another thread, while a book is being made. */
  fun word(said: String): FloatArray = synchronized(alone) { if (closed) FloatArray(0) else say(Phrases.cut(said, tokenizer).first()) }

  private fun sound(latents: List<FloatArray>): FloatArray {
    val flat = FloatArray(latents.size * LATENT) { latents[it / LATENT][it % LATENT] }
    return Onnx.floats(flat, 1, latents.size.toLong(), LATENT.toLong()).use { x ->
      mimi.run(mapOf("latent" to x)).use { level((it.get(0) as OnnxTensor).toFloats()) }
    }
  }

  private fun generate(ids: IntArray, limit: Int): List<FloatArray> {
    val text = FloatArray(ids.size * DIM) { i -> half(embeddings.get(ids[i / DIM] * DIM + i % DIM)) }
    val out = ArrayList<FloatArray>()
    var state = step(text, speaker, FloatArray(LATENT))
    try {
      var input = bos
      var left = -1  // pieces still to make after the model said that it is done: the last sound fades in them
      while (out.size < limit && left != 0) {
        val noise = FloatArray(LATENT) { (random.nextGaussian() * NOISE).toFloat() }
        val next = step(embed(input), state, noise)
        state.close()
        state = next
        if (left > 0) left-- else if (next.tensor("eos_logit").toFloats()[0] > EOS) left = TAIL
        input = next.tensor("latent").toFloats()
        out += input
      }
    } finally {
      state.close()
    }
    return out.ifEmpty { listOf(bos) }
  }

  private fun embed(latent: FloatArray) = FloatArray(DIM) { r ->
    var s = 0f
    for (c in 0 until LATENT) s += project[r * LATENT + c] * latent[c]
    s
  }

  private fun step(input: FloatArray, past: OrtSession.Result?, noise: FloatArray): OrtSession.Result {
    val own = ArrayList<OnnxTensor>()
    try {
      val feed = HashMap<String, OnnxTensor>()
      feed["inputs_embeds"] = Onnx.floats(input, 1, (input.size / DIM).toLong(), DIM.toLong()).also { own += it }
      feed["noise"] = Onnx.floats(noise, 1, LATENT.toLong()).also { own += it }
      for (i in 0 until LAYERS) for (kind in listOf("key", "value")) {
        feed["past_${kind}_$i"] = past?.tensor("present_${kind}_$i") ?: Onnx.floats(FloatArray(0), 1, 16, 0, 64).also { own += it }
      }
      return flow.run(feed)
    } finally {
      own.forEach { it.close() }
    }
  }

  override fun close() = synchronized(alone) {
    closed = true
    speaker.close()
    flow.close()
    mimi.close()
    front.close()
  }

  companion object {
    const val SAMPLE_RATE = 24_000
    private const val CLAUSE_GAP = 6240  // samples of silence after a comma and at a breath without one: 0.26 s, as narrators pause
    private const val PHRASE_GAP = 480  // and where a long clause had to be cut
    private const val TAIL = 3
    private const val TRIES = 3

    /** Seconds a phrase may take: a third more than its letters did on average in 169 phrases of real books, and a little for very short ones. */
    private fun longest(phrase: String) = 1.33 * (0.115 + 0.068 * phrase.count { it.isLetter() }) + 0.25
    private const val DIM = 1024
    private const val LATENT = 32
    private const val LAYERS = 6
    private const val FRAME_RATE = 12.5
    private const val EOS = -2f
    private val NOISE = sqrt(0.3)

    /** Brings quiet and loud utterances to one level, so a chapter does not jump in volume. */
    private fun level(x: FloatArray): FloatArray {
      var sum = 0.0
      var peak = 0f
      var n = 0
      for (v in x) {
        if (abs(v) > peak) peak = abs(v)
        if (abs(v) > 0.01f) { sum += v * v; n++ }
      }
      if (n == 0) return x
      val gain = minOf(0.11 / Math.sqrt(sum / n), 0.95 / peak, 6.0).toFloat()
      return FloatArray(x.size) { x[it] * gain }
    }

    /** IEEE half precision to float. */
    fun half(h: Short): Float {
      val bits = h.toInt() and 0xFFFF
      val sign = if (bits and 0x8000 != 0) -1f else 1f
      val exp = (bits shr 10) and 0x1F
      val man = bits and 0x3FF
      return sign * when (exp) {
        0 -> man * 5.9604645e-8f
        31 -> if (man == 0) Float.POSITIVE_INFINITY else Float.NaN
        else -> Float.fromBits(((exp + 112) shl 23) or (man shl 13))
      }
    }
  }
}

/** The voice's SentencePiece BPE over phonemes: the best-ranked pair of neighbours is joined until none is left. */
class PhonemeTokenizer(private val ids: Map<String, Int>, private val scores: FloatArray) {
  fun encode(text: String): IntArray {
    val parts = ("▁" + text.trim().replace(Regex("\\s+"), "▁")).map { it.toString() }.toMutableList()
    while (true) {
      var best = -1
      var score = Float.NEGATIVE_INFINITY
      for (i in 0 until parts.size - 1) {
        val id = ids[parts[i] + parts[i + 1]] ?: continue
        if (scores[id] > score) { score = scores[id]; best = i }
      }
      if (best < 0) break
      parts[best] = parts[best] + parts.removeAt(best + 1)
    }
    return IntArray(parts.size) { ids[parts[it]] ?: 0 }
  }

  companion object {
    fun load(file: File): PhonemeTokenizer {
      val pieces = JSONObject(file.readText()).getJSONArray("pieces")
      val ids = HashMap<String, Int>(pieces.length() * 2)
      val scores = FloatArray(pieces.length()) { i ->
        val p = pieces.getJSONArray(i)
        ids[p.getString(0)] = i
        p.getDouble(1).toFloat()
      }
      return PhonemeTokenizer(ids, scores)
    }
  }
}
