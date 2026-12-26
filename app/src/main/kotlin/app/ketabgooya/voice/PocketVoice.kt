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
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * pocket-tts-farsi-v2 (CC BY-NC 4.0, non-commercial): a language model over sound that makes 80 ms at a time.
 * More natural than [AvaVoice] and much slower. English words inside a sentence are said by [fallback].
 */
class PocketVoice(dir: File, voiceFile: String, private val front: FrontEnd, private val fallback: AvaVoice, threads: Int) : Voice {
  private val flow = Onnx.session(File(dir, "pocket_flow.onnx"), threads)
  private val mimi = Onnx.session(File(dir, "pocket_decoder.onnx"), threads)
  private val embeddings = File(dir, "pocket_text.bin").readBytes().let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer() }
  private val project = Onnx.readFloats(File(dir, "pocket_proj.bin"))
  private val bos = Onnx.readFloats(File(dir, "pocket_bos.bin"))
  private val tokenizer = PhonemeTokenizer.load(File(dir, "pocket_tokens.json"))
  private val random = Random(7)
  private val speaker: OrtSession.Result  // the model's memory after hearing the voice sample

  init {
    val sample = Onnx.readFloats(File(dir, voiceFile))
    speaker = step(sample, null, FloatArray(LATENT))
  }

  override fun speak(text: String): FloatArray {
    val parts = LanguageSpanSplitter.split(text).flatMap { span ->
      if (span.lang == LanguageSpanSplitter.Lang.EN) listOf(fallback.speakEnglish(span.text))
      else front.pieces(span.text).filter { !it.first }.flatMap { (_, phonemes) -> chunks(phonemes, tokenizer).map(::say) }
    }
    return AvaVoice.join(parts, 2400)
  }

  private fun say(chunk: String): FloatArray {
    val ids = tokenizer.encode(chunk)
    val limit = ceil((ids.size / 3.0 + 2) * FRAME_RATE).toInt()
    var latents = generate(ids, limit)
    // a run that never stops has lost the thread: try again, then keep the last attempt
    var tries = 1
    while (latents.size >= limit && tries++ < 3) latents = generate(ids, limit)
    val flat = FloatArray(latents.size * LATENT) { latents[it / LATENT][it % LATENT] }
    return Onnx.floats(flat, 1, latents.size.toLong(), LATENT.toLong()).use { x ->
      mimi.run(mapOf("latent" to x)).use { AvaVoice.level((it.get(0) as OnnxTensor).toFloats()) }
    }
  }

  private fun generate(ids: IntArray, limit: Int): List<FloatArray> {
    val text = FloatArray(ids.size * DIM) { i -> half(embeddings.get(ids[i / DIM] * DIM + i % DIM)) }
    val out = ArrayList<FloatArray>()
    var state = step(text, speaker, FloatArray(LATENT))
    try {
      var input = bos
      while (out.size < limit) {
        val noise = FloatArray(LATENT) { (random.nextGaussian() * NOISE).toFloat() }
        val next = step(embed(input), state, noise)
        state.close()
        state = next
        if (next.tensor("eos_logit").toFloats()[0] > EOS) break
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

  override fun close() {
    speaker.close()
    flow.close()
    mimi.close()
    fallback.close()  // also closes the front end
  }

  companion object {
    private const val DIM = 1024
    private const val LATENT = 32
    private const val LAYERS = 6
    private const val FRAME_RATE = 12.5
    private const val EOS = -2f
    private val NOISE = sqrt(0.3)
    private const val MAX_TOKENS = 17

    /** Cuts phonemes into pieces the model can hold, never right after an ezafe, which ties two words together. */
    fun chunks(phonemes: String, tokenizer: PhonemeTokenizer): List<String> {
      val out = mutableListOf<String>()
      var words = mutableListOf<String>()
      fun text(w: List<String>) = w.joinToString(" ") { it.replace("-", "").replace('Z', ';') }
      for (w in phonemes.split(' ').filter { it.isNotEmpty() }) {
        if (words.isNotEmpty() && tokenizer.encode(text(words + w)).size > MAX_TOKENS && !words.last().endsWith("-e") && !words.last().endsWith("-ye")) {
          out += text(words)
          words = mutableListOf()
        }
        words += w
      }
      if (words.isNotEmpty()) out += text(words)
      return out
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
