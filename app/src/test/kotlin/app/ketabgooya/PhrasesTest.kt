package app.ketabgooya

import app.ketabgooya.voice.PhonemeTokenizer
import app.ketabgooya.voice.Phrases
import app.ketabgooya.voice.Silence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class PhrasesTest {
  /** One token for every letter. */
  private val letters = PhonemeTokenizer(emptyMap(), FloatArray(0))

  @Test fun aClauseIsSaidInOneGo() = assertEquals(listOf("man raftam va ?u ?Amad"), Phrases.cut("man raftam va ?u ?Amad", letters))

  @Test fun aClauseIsCutAtItsBreaths() {
    assertEquals(listOf("qatAr be ?istgAh resid", "va mosAferAn piyAde Sodand"), Phrases.breaths("qatAr be ?istgAh resid/ va mosAferAn piyAde Sodand", letters))
    assertEquals(listOf("man raftam"), Phrases.breaths("man/ raftam", letters))  // a word alone is too short for the voice
    assertEquals(listOf("man raftam va ?u ?Amad"), Phrases.breaths("man raftam va ?u ?Amad", letters))
  }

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

  @Test fun silenceAroundAndInsideSpeechIsCut() {
    fun tone(ms: Int) = FloatArray(ms * 24) { 0.2f * sin(it * 0.1f) }
    fun quiet(ms: Int) = FloatArray(ms * 24)
    val x = Silence.trim(quiet(1100) + tone(500) + quiet(600) + tone(500) + quiet(700))
    assertEquals(30 + 500 + 200 + 500 + 50, x.size / 24)
    assertEquals(500, Silence.trim(quiet(500)).size / 24)
  }

  @Test fun theRoomAroundASentenceIsCutButNotItsSoftSounds() {
    fun tone(ms: Int, loud: Float) = FloatArray(ms * 24) { loud * sin(it * 0.1f) }
    val room = 0.0026f
    val x = Silence.trim(tone(400, room) + tone(500, 0.2f) + tone(500, room), 45)
    assertEquals(30 + 120 + 500 + 180 + 50, x.size / 24)
    val t = tone(80, 0.0001f) + tone(40, 0.006f)  // the end of `goft`
    assertEquals(30 + 500 + 120 + 50, Silence.trim(tone(200, 0f) + tone(500, 0.2f) + t + tone(200, 0f)).size / 24)
    val soft = tone(60, 0.006f)  // `h` after a long comma: what is cut lies before it
    val y = Silence.trim(tone(500, 0.2f) + tone(700, 0f) + soft + tone(500, 0.2f), 45)
    assertEquals(500 + 450 + 500, y.size / 24)
    assertTrue((950 - 60 until 950).all { ms -> (0 until 24).any { abs(y[ms * 24 + it]) > 0.0005f } })
  }
}
