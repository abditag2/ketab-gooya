package app.ketabgooya

import app.ketabgooya.voice.PhonemeTokenizer
import app.ketabgooya.voice.Phrases
import app.ketabgooya.voice.Pronouncer
import app.ketabgooya.voice.Silence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class PhrasesTest {
  /** One token for every letter. */
  private val letters = PhonemeTokenizer(emptyMap(), FloatArray(0))

  @Test fun aSentenceStaysWhole() = assertEquals(listOf("na man raftam va ?u ?Amad,"), Phrases.cut(listOf("na", "man raftam va ?u ?Amad"), letters))

  @Test fun aVeryLongOneIsCutAtItsComma() {
    val half = "man raftam va ?u ?Amad be xAne va dar rA bast"
    assertEquals(listOf("$half,", "$half,"), Phrases.cut(listOf(half, half), letters))
  }

  @Test fun withoutACommaItIsCutWhereAReaderBreathes() {
    val clause = "man ?az madrese be xAne raftam va dar rAh"
    val parts = Phrases.cut(listOf("$clause $clause goft ke miAyad"), letters)
    assertTrue(parts.toString(), parts.size > 1 && parts.drop(1).all { it.startsWith("va ") })
  }

  @Test fun anEzafeIsNeverCut() {
    val parts = Phrases.cut(listOf(List(8) { "ketAb-e xub-e man ?injAst" }.joinToString(" ")), letters)
    assertTrue(parts.toString(), parts.size > 1 && parts.none { it.endsWith("ketAbe") || it.endsWith("xube") })
  }

  @Test fun repeatedWordsGo() {
    assertEquals("Sab ke Sod", Pronouncer.once("Sab ke Sod Sod ke Sod", 3))
    assertEquals("yeki yeki ?Amad", Pronouncer.once("yeki yeki ?Amad", 2))
  }

  @Test fun silenceAroundAndInsideSpeechIsCut() {
    fun tone(ms: Int) = FloatArray(ms * 24) { 0.2f * sin(it * 0.1f) }
    fun quiet(ms: Int) = FloatArray(ms * 24)
    val x = Silence.trim(quiet(1100) + tone(500) + quiet(600) + tone(500) + quiet(700))
    assertEquals(20 + 500 + 200 + 500 + 20, x.size / 24)
    val hiss = FloatArray(200 * 24) { 0.004f * sin(it * 0.1f) }
    assertEquals(20 + 500 + 20, Silence.trim(quiet(300) + tone(500) + quiet(100) + hiss).size / 24)  // not the end of a word
    assertEquals(500, Silence.trim(quiet(500)).size / 24)
  }
}
