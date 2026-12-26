package app.ketabgooya

import app.ketabgooya.book.SpeechText
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.PersianPhonemeMapper
import app.ketabgooya.voice.Pronouncer
import app.ketabgooya.voice.Voice
import app.ketabgooya.voice.VoiceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs the real voices on the computer. Skipped until scripts/fetch_models.sh has run. */
class VoiceTest {
  private val dir = File("src/main/assets/models")
  private val english by lazy {
    EnglishPhonemizer.fromMaps(PersianPhonemeMapper.SYMBOL_TO_ID, File("src/main/assets/lexicon_en.tsv").readLines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') })
  }

  @Before fun models() = assumeTrue(File(dir, "ava.onnx").exists())

  @Test fun vowelsAndEzafes() {
    Pronouncer(dir, 2).use { p ->
      assertEquals("Sab-e sard-e zemestAn bud va sedA-ye bAd dar kuCehAye bArik-e Sahr mipiCid", p.phonemes("شب سرد زمستان بود و صدای باد در کوچه‌های باریک شهر می‌پیچید"))
      assertEquals("mAdar CerAq-e kuCak-e ?otAq rA roSan kard va kenAre-ye panjare neSast", p.phonemes("مادر چراغ کوچک اتاق را روشن کرد و کنار پنجره نشست"))
    }
  }

  @Test fun correctionsWin() {
    FrontEnd(Pronouncer(dir, 2), mapOf("ژاله" to "پروانه")).use { f ->
      val said = f.pieces("ژاله آمد.").first { !it.first }.second
      assertTrue(said, "parvAne" in said)
    }
  }

  @Test fun everyVoiceSpeaks() {
    val text = "این کتاب۱ در سال ۱۳۱۵ چاپ شد؛ نویسنده‌اش آن را Blind Owl نامید. آیا کسی هنوز منتظر او بود؟"
    for (id in VoiceId.entries) Voice.open(id, dir, english, emptyMap(), 3).use { v ->
      val start = System.nanoTime()
      val x = SpeechText.utterances(text).map { v.speak(it.text) }
      val took = (System.nanoTime() - start) / 1e9
      val seconds = x.sumOf { it.size } / 24000.0
      println("$id: %.1f s of speech, %.1fx real time".format(seconds, seconds / took))
      assertTrue("$id: $seconds s", seconds in 5.0..16.0)
      assertTrue(x.all { u -> u.all { it.isFinite() && it in -1f..1f } && u.any { kotlin.math.abs(it) > 0.1f } })
      wav(File("build/voice-$id.wav"), x.flatMap { it.asList() }.toFloatArray())
    }
  }

  private fun wav(f: File, x: FloatArray) {
    val b = ByteBuffer.allocate(44 + x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + x.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
      .putInt(24000).putInt(48000).putShort(2).putShort(16).put("data".toByteArray()).putInt(x.size * 2)
    for (v in x) b.putShort((v * 32767).toInt().toShort())
    f.writeBytes(b.array())
  }
}
