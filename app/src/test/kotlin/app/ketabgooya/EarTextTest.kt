package app.ketabgooya

import app.ketabgooya.voice.Ear
import app.ketabgooya.voice.Take
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

/** What counts as said wrongly, for sounds that were heard clearly. The network itself is not needed. */
class EarTextTest {
  private val signs = "_ ACQSZabcdefghijklmnopqrstuvxyz"

  /** As the network would write down [text] when it is said clearly: every letter for two steps, then silence for one. */
  private fun heard(text: String) = Ear.Fit(text.flatMap { c -> listOf(c, c, '_') }.flatMap { c -> signs.map { ln(if (it == c) 0.9 else 0.1 / 31).toFloat() } }.toFloatArray())

  private fun wrong(heard: String, vararg words: String) = Ear.heard(heard(heard), words.toList()).slips.size

  @Test fun aWordSaidWrongly() {
    assertEquals(0, wrong("ketAbe xub", "ketAb-e", "xub"))
    assertEquals(1, wrong("ketAb xub", "ketAb-e", "xub"))  // the ezafe is missing
    assertEquals(1, wrong("ketAbe xub", "ketAb", "xub"))  // one too many
    assertEquals(1, wrong("xAneye sefid", "xAne", "sefid"))
    assertEquals(0, wrong("xAneye sefid", "xAne-ye", "sefid"))
    assertEquals(1, wrong("mard Amad", "mord", "Amad"))  // another vowel
    assertEquals(2, wrong("mard Amade bud", "mord", "Amad", "bud"))
  }

  @Test fun whatNobodyCallsAMistake() {
    assertEquals(0, wrong("moalem", "mo?allem"))
    assertEquals(0, wrong("ketAb o daftar", "ketAb", "va", "daftar"))
    assertEquals(0, wrong("rAyegAn", "rA?egAn"))
  }

  @Test fun aPauseWhereNobodyWouldMakeOne() {
    assertEquals(0, wrong("sib zamini", "sib+", "zamini"))
    assertEquals(1, wrong("sib____ zamini", "sib+", "zamini"))
    assertEquals(0, wrong("sib____ zamini", "sib", "zamini"))  // here a narrator might
    assertEquals(2, wrong("seb____ zamini", "sib+", "zamini"))
  }

  @Test fun whereAWordIsSaid() {
    assertEquals(listOf(Ear.Place(0, 9), Ear.Place(6, 14)), heard("ketAb xub").let { it.places(it.spans(listOf("ketAb", "xub"))) })
  }

  /** Sounds that can be read off the speech: each frame is as loud as its number. */
  private fun speech(x: List<IntArray>, from: Int, to: Int) = FloatArray((to - from) * Take.FRAME + if (from == 0) Take.QUIET else 0) { i -> (i + from * Take.FRAME - if (from == 0) Take.QUIET else 0).let { if (it < 0) 0f else x[0][it / Take.FRAME].toFloat() } }

  /** A sentence of three words, 30 frames each; the middle one was said without its ezafe. */
  private val long = List(8) { IntArray(90) { it } }.let { Take(it, speech(it, 0, 90)) }
  private val noEzafe = Ear.Heard(listOf(Ear.Slip(1, 2, 1.5)), listOf(Ear.Place(0, 30), Ear.Place(30, 60), Ear.Place(60, 90)))

  private fun mended(hear: (FloatArray, List<String>, IntRange) -> Ear.Heard, first: Ear.Heard = noEzafe, fill: (List<IntArray>, String) -> List<IntArray>) =
    Ear.mended(long, first, listOf("yek", "ketAb-e", "xub"), listOf("یِک", "کِتابِ", "خوب"), -1, fill, ::speech, hear)

  /** Only the place of the wrong word is said again, two frames longer; the speech is that of the whole new sentence. */
  @Test fun onlyTheWrongWordAgain() {
    val right = (0..28).toList() + List(34) { 100 } + (61..89)
    val out = mended({ x, words, at ->
      assertEquals(listOf("yek", "ketAb-e", "xub") to 0..2, words to at)
      assertEquals(Take.start(92), x.size)
      if (x.any { it == 100f }) Ear.Heard(emptyList(), emptyList()) else noEzafe
    }) { part, text ->
      assertEquals("یِک کِتابِ خوب", text)
      assertEquals(right.map { if (it == 100) -1 else it }, part[0].toList())
      part.map { l -> IntArray(l.size) { if (l[it] < 0) 100 else l[it] } }
    }
    assertEquals(right, out.sounds[7].toList())
    assertEquals(speech(out.sounds, 0, 92).toList(), out.speech.toList())
  }

  /** Of a pause between two words only the joint is said again, in the time that it needs. */
  @Test fun aPauseIsClosed() {
    val pause = Ear.Heard(listOf(Ear.Slip(1, -10, 1.0, Ear.Place(52, 68))), noEzafe.places)
    val out = mended({ x, _, _ -> if (x.any { it == 100f }) Ear.Heard(emptyList(), emptyList()) else pause }, pause) { part, text ->
      assertEquals("یِک کِتابِ خوب", text)
      part.map { l -> IntArray(l.size) { if (l[it] < 0) 100 else l[it] } }
    }
    assertEquals((0..51).toList() + List(6) { 100 } + (68..89), out.sounds[0].toList())
    assertEquals(speech(out.sounds, 0, 80).toList(), out.speech.toList())
  }

  @Test fun whatIsNotBetterIsNotKept() {
    var times = 0
    assertTrue(mended({ _, _, _ -> noEzafe }) { part, _ -> part.also { times++ } } === long)
    assertEquals(2, times)
  }

  @Test fun sixteenThousandSamplesASecond() {
    val rate = Ear.slower(FloatArray(24_000) { if (it == 12_000) 1f else 0f })
    assertEquals(16_000, rate.size)
    assertEquals(8_000, rate.indices.maxBy { rate[it] })
    assertTrue(rate.max() in 0.6f..0.7f)
  }
}
