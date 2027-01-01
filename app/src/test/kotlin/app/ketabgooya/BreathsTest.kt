package app.ketabgooya

import app.ketabgooya.voice.Breaths
import app.ketabgooya.voice.PhonemeTokenizer
import app.ketabgooya.voice.Phrases
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** No model needed: the table is a text file. */
class BreathsTest {
  private val breaths = File("src/main/assets/models/breaths.tsv").useLines { Breaths(it) }
  private val letters = PhonemeTokenizer(emptyMap(), FloatArray(0))  // one token for every letter

  /** 24 sentences of our own: `clause | clause<TAB>places|places`, as the Python that the table was measured with answers. */
  @Test fun sameAsTheMeasuredOne() {
    val rows = javaClass.getResource("/breaths.tsv")!!.readText().lines().filter { it.isNotBlank() }.map { it.split('\t') }
    assertEquals(24, rows.size)
    for ((text, places) in rows) {
      val clauses = text.split(" | ").map { it.split(' ') }
      val right = places.split('|').map { p -> p.split(',').filter { it.isNotEmpty() }.map(String::toInt).toSet() }
      assertEquals(text, right, breaths.after(clauses))
    }
  }

  @Test fun aBreathBeforeAnd() {
    val words = "قطار با نیم ساعت تأخیر به ایستگاه رسید و مسافران خسته یکی‌یکی از پله‌های آن پایین آمدند".split(' ')
    assertEquals(listOf(setOf(words.indexOf("رسید"))), breaths.after(listOf(words)))
  }

  @Test fun noBreathInTheMiddleOfAPhrase() {
    val words = "قطار با نیم ساعت تأخیر به ایستگاه رسید و مسافران خسته یکی‌یکی از پله‌های آن پایین آمدند".split(' ')
    val never = breaths.never(listOf(words)).single().map { words[it] }
    assertEquals(listOf("با", "به", "و", "از"), listOf("با", "به", "رسید", "و", "از").filter { it in never })
  }

  @Test fun aClauseIsCutAtItsBreaths() {
    assertEquals(listOf("qatAr be ?istgAh resid", "va mosAferAn piyAde Sodand"), Phrases.breaths("qatAr be ?istgAh resid/ va mosAferAn piyAde Sodand", letters))
    assertEquals(listOf("man raftam"), Phrases.breaths("man/ raftam", letters))  // a word alone is too short for the voice
    assertEquals(listOf("man raftam va ?u ?Amad"), Phrases.breaths("man raftam va ?u ?Amad", letters))
  }
}
