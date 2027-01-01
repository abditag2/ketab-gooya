package app.ketabgooya

import app.ketabgooya.voice.Ear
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

  @Test fun whereAWordIsSaid() {
    assertEquals(listOf(Ear.Place(0, 9), Ear.Place(6, 14)), heard("ketAb xub").places(listOf("ketAb", "xub")))
  }

  /** A sentence of three words, 10 frames each: the middle one was said without its ezafe, so only its place is said again, two frames longer. */
  @Test fun onlyTheWrongWordAgain() {
    val heard = Ear.Heard(listOf(Ear.Slip(1, 2)), 1.5, listOf(Ear.Place(0, 10), Ear.Place(10, 20), Ear.Place(20, 30)))
    val x = List(8) { IntArray(30) { it } }
    val out = Ear.again(x, heard, listOf("یِک", "کِتابِ", "خوب"), -1) { part, text ->
      assertEquals("یِک کِتابِ خوب", text)
      assertEquals((0..8).toList() + List(14) { -1 } + (21..29), part[0].toList())
      part.map { l -> IntArray(l.size) { if (l[it] < 0) 100 else l[it] } }
    }
    assertEquals(32, out[7].size)
    assertEquals((0..8).toList() + List(14) { 100 } + (21..29), out[7].toList())
  }

  @Test fun sixteenThousandSamplesASecond() {
    val rate = Ear.slower(FloatArray(24_000) { if (it == 12_000) 1f else 0f })
    assertEquals(16_000, rate.size)
    assertEquals(8_000, rate.indices.maxBy { rate[it] })
    assertTrue(rate.max() in 0.6f..0.7f)
  }
}
