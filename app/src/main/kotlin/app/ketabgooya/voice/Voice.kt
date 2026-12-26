package app.ketabgooya.voice

import app.ketabgooya.voice.Onnx.tensor
import app.ketabgooya.voice.Onnx.toFloats
import java.io.File
import kotlin.math.abs

/** The voices a reader can choose. */
enum class VoiceId(val title: String, val note: String) {
  MANA("مانا", "سریع • زن"),
  PARISA("پریسا", "سریع • زن"),
  ROYA("رویا", "طبیعی‌تر، کندتر • زن"),
  NEWS("کاوه", "طبیعی‌تر، کندتر • مرد");

  val natural get() = this == ROYA || this == NEWS
}

/** Says one utterance as 24 kHz mono samples. */
interface Voice : AutoCloseable {
  fun speak(text: String): FloatArray

  companion object {
    const val SAMPLE_RATE = 24_000

    fun open(id: VoiceId, dir: File, english: EnglishPhonemizer, corrections: Map<String, String>, threads: Int): Voice {
      val front = FrontEnd(Pronouncer(dir, threads), corrections)
      val fast = AvaVoice(dir, front, english, if (id == VoiceId.PARISA) 0 else 2, threads)
      return if (id.natural) PocketVoice(dir, if (id == VoiceId.ROYA) "voice_f.bin" else "voice_m.bin", front, fast, threads) else fast
    }
  }
}

/** Persian text to pieces a voice can say: punctuation marks and clauses in phonemes. */
class FrontEnd(private val pronouncer: Pronouncer, corrections: Map<String, String>) : AutoCloseable {
  private val rules = corrections.entries.filter { it.key.isNotBlank() }.sortedByDescending { it.key.length }.map { (from, to) ->
    Regex("(?<![\\p{L}\\p{N}\\u200c])${Regex.escape(from)}(?![\\p{L}\\p{N}\\u200c])") to to
  }

  /** (true, mark) or (false, phonemes), in order. */
  fun pieces(text: String): List<Pair<Boolean, String>> {
    var s = text
    for ((pattern, to) in rules) s = pattern.replace(s, Regex.escapeReplacement(to))
    s = PersianTextNormalizer.ensureTerminalMark(PersianTextNormalizer.normalize(s, convertEnglishUi = false))
    return PersianPhonemeMapper.splitPunctChunks(s).mapNotNull { (mark, piece) ->
      if (mark) true to piece
      else if (piece.none { it.isLetterOrDigit() }) null
      else false to pronouncer.phonemes(piece)
    }
  }

  override fun close() = pronouncer.close()
}

/** tiny-ava v2 (Mehdi Allahyari, CC BY 4.0): small and many times faster than real time. Also says the English parts. */
class AvaVoice(dir: File, private val front: FrontEnd, private val english: EnglishPhonemizer, private val speaker: Long, threads: Int) : Voice {
  constructor(dir: File, front: FrontEnd, english: EnglishPhonemizer, speaker: Int, threads: Int) :
    this(dir, front, english, speaker.toLong(), threads)

  private val session = Onnx.session(File(dir, "ava.onnx"), threads)

  override fun speak(text: String): FloatArray {
    val parts = LanguageSpanSplitter.split(text).map { span ->
      if (span.lang == LanguageSpanSplitter.Lang.EN) speakEnglish(span.text) else speakPieces(front.pieces(span.text))
    }
    return join(parts, 1300)
  }

  fun speakEnglish(text: String): FloatArray {
    val t = english.phonemize(text) ?: return FloatArray(0)
    return run(t.tokenIds, t.stressIds, ENGLISH)
  }

  private fun speakPieces(pieces: List<Pair<Boolean, String>>): FloatArray {
    val t = PersianPhonemeMapper.buildTokenSequence(pieces.map { (mark, s) -> mark to if (mark) s else PersianPhonemeMapper.repr1ToWords(s) })
      ?: return FloatArray(0)
    return run(t.tokenIds, t.stressIds, speaker)
  }

  private fun run(tokens: LongArray, stress: LongArray, voice: Long): FloatArray {
    require(tokens.size <= MAX_TOKENS) { "utterance too long: ${tokens.size} phonemes" }
    val n = tokens.size.toLong()
    val inputs = mapOf(
      "tokens" to Onnx.longs(tokens, 1, n), "stress" to Onnx.longs(stress, 1, n), "voice" to Onnx.longs(longArrayOf(voice), 1),
      "speed" to Onnx.floats(floatArrayOf(SPEED), 1), "pitch_shift" to Onnx.floats(floatArrayOf(0f), 1),
      "pitch_range" to Onnx.floats(floatArrayOf(1.05f), 1),
    )
    try {
      return session.run(inputs).use { level(it.tensor("audio").toFloats()) }
    } finally {
      inputs.values.forEach { it.close() }
    }
  }

  override fun close() {
    session.close()
    front.close()
  }

  companion object {
    private const val ENGLISH = 3L
    private const val MAX_TOKENS = 512
    private const val SPEED = 0.95f  // a listener follows a book more easily a little slower

    fun join(parts: List<FloatArray>, gap: Int): FloatArray {
      val some = parts.filter { it.isNotEmpty() }
      if (some.size == 1) return some[0]
      val out = FloatArray(some.sumOf { it.size } + gap * maxOf(0, some.size - 1))
      var at = 0
      for (p in some) {
        p.copyInto(out, at)
        at += p.size + gap
      }
      return out
    }

    /** Brings quiet and loud utterances to one level, so a chapter does not jump in volume. */
    fun level(x: FloatArray): FloatArray {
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
  }
}
