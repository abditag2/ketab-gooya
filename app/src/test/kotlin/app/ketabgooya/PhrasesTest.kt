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

  @Test fun aClauseIsSaidInOneGo() = assertEquals(listOf("man raftam va ?u ?Amad"), Phrases.cut("man raftam va ?u ?Amad", letters))

  @Test fun veryLongClausesAreCutWhereAReaderBreathes() {
    val parts = Phrases.cut("man bA hame-ye dustAn-e qadimi-ye pedar be xAne-ye bozorg-e ?u raftam va ?u bA bacehA-ye kucak-e hamsAye be bAzAr-e Soluq-e Sahr ?Amad", letters)
    assertEquals(parts.toString(), 2, parts.size)
    assertTrue(parts.toString(), parts[1].startsWith("va ?u"))
  }

  @Test fun goftKeStaysTogether() {
    val parts = Phrases.cut("?u bA hame-ye dustAn-e qadimi-ye pedar be xAne-ye bozorg-e mA ?Amad va goft ke man fardA bA bacehA-ye kucak-e hamsAye be bAzAr miravam", letters)
    assertTrue(parts.toString(), parts.size == 2 && parts.none { it.endsWith("goft") })
  }

  @Test fun anEzafeIsNeverCut() {
    val parts = Phrases.cut("ketAb-e xub-e man ?injAst", letters)
    assertTrue(parts.toString(), parts.none { it.endsWith("ketAbe") || it.endsWith("xube") })
  }

  @Test fun shortClausesJoin() = assertEquals(listOf("na man raftam"), Phrases.join(listOf("na", "man raftam"), letters))

  @Test fun repeatedWordsGo() {
    assertEquals("Sab ke Sod", Pronouncer.once("Sab ke Sod Sod ke Sod", 3))
    assertEquals("yeki yeki ?Amad", Pronouncer.once("yeki yeki ?Amad", 2))
  }

  @Test fun silenceAroundAndInsideSpeechIsCut() {
    fun tone(ms: Int) = FloatArray(ms * 24) { 0.2f * sin(it * 0.1f) }
    fun quiet(ms: Int) = FloatArray(ms * 24)
    val x = Silence.trim(quiet(1100) + tone(500) + quiet(600) + tone(500) + quiet(700))
    assertEquals(30 + 500 + 200 + 500 + 50, x.size / 24)
    assertEquals(500, Silence.trim(quiet(500)).size / 24)
  }
}
