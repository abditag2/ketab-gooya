package app.ketabgooya

import app.ketabgooya.book.SpeechText
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.Pronouncer
import app.ketabgooya.voice.Voice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs the real voice on the computer. Skipped until scripts/fetch_models.sh has run. */
class VoiceTest {
  private val dir = File("src/main/assets/models")
  private val english by lazy {
    EnglishPhonemizer(File("src/main/assets/lexicon_en.tsv").readLines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') })
  }

  @Before fun models() = assumeTrue(File(dir, "pocket_flow.onnx").exists())

  @Test fun vowelsAndEzafes() {
    Pronouncer(dir, 2).use { p ->
      assertEquals("Sab-e sard-e zemestAn bud va sedA-ye bAd dar kuCehAye bArik-e Sahr mipiCid", p.phonemes(listOf("شب سرد زمستان بود و صدای باد در کوچه‌های باریک شهر می‌پیچید")).single())
      assertEquals("mAdar CerAq-e kuCak-e ?otAq rA roSan kard va kenAre-ye panjare neSast", p.phonemes(listOf("مادر چراغ کوچک اتاق را روشن کرد و کنار پنجره نشست")).single())
    }
  }

  @Test fun shortClausesDoNotStutter() {
    FrontEnd(Pronouncer(dir, 2), emptyMap()) { english }.use { f ->
      assertEquals(listOf("na"), f.clauses("نه."))
      assertEquals(listOf("mAdar goft", "na", "nemi?Ayam"), f.clauses("مادر گفت: «نه، نمی‌آیم.»").map { it.replace("nemiAyam", "nemi?Ayam") })
      assertEquals(listOf("Sab ke Sod", "raft"), f.clauses("شب که شد، رفت."))
      assertEquals(listOf("?a?sAb xordkon ?ast", "na"), f.clauses("اعصاب‌خردکن است، نه؟"))
      assertEquals(listOf("yek nafar kAfi nabud"), f.clauses("یکنفر کافی نبود"))
      assertEquals(listOf("hamAn qiAfe", "va dar ?eyne hAl ?AzAd"), f.clauses("همان قیافه، و درعین حال آزاد!"))
      assertEquals(listOf("be"), f.clauses("ب"))
      assertEquals(listOf("xob", "ba?d"), f.clauses("خب، بعد؟"))
    }
  }

  @Test fun correctionsWin() {
    FrontEnd(Pronouncer(dir, 2), mapOf("ژاله" to "پروانه", "Hedayat" to "هدایت")) { english }.use { f ->
      assertTrue("parvAne" in f.clauses("ژاله آمد.").single())
      assertTrue("hedAyat" in f.clauses("کتاب Hedayat را خواند.").single())
    }
  }

  @Test fun foreignWordsAreSaidInTheSameBreath() {
    FrontEnd(Pronouncer(dir, 2), emptyMap()) { english }.use { f ->
      val said = f.clauses("نویسنده آن را Blind Owl نامید، و رفت.")
      assertEquals(said.toString(), 2, said.size)
      assertTrue(said[0], "blAynd" in said[0] && "nAmid" in said[0])
      assertEquals(listOf("?estrit", "?an"), f.clauses("Street. An"))
    }
  }

  @Test fun theVoiceSpeaks() {
    val texts = mapOf(
      "novel" to "شب سرد زمستان بود و صدای باد در کوچه‌های باریک می‌پیچید. مادر چراغ را روشن کرد و کنار پنجره نشست. آیا کسی هنوز منتظر او بود؟",
      "foreign" to "این کتاب در سال ۱۳۱۵ چاپ شد؛ نویسنده‌اش آن را Blind Owl نامید. تام با The New York Times در London حرف زد.",
    )
    Voice(dir, FrontEnd(Pronouncer(dir, 3), emptyMap()) { english }, 3).use { v ->
      for ((name, text) in texts) {
        val start = System.nanoTime()
        val x = SpeechText.utterances(text).map { v.speak(it.text) }
        val took = (System.nanoTime() - start) / 1e9
        val seconds = x.sumOf { it.size } / 24000.0
        println("$name: %.1f s of speech, %.1fx real time".format(seconds, seconds / took))
        assertTrue("$name: $seconds s", seconds in 5.0..20.0)
        assertTrue(x.all { u -> u.all { it.isFinite() && it in -1f..1f } && u.any { kotlin.math.abs(it) > 0.1f } })
        wav(File("build/voice-$name.wav"), x.flatMap { it.asList() + List(9000) { 0f } }.toFloatArray())
      }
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
