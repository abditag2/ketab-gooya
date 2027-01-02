package app.ketabgooya

import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.SetPhrases
import app.ketabgooya.voice.StandardText
import org.junit.Assert.assertEquals
import org.junit.Test

class SetPhrasesTest {
  /** [printed] with every phrase that is found in it as it is said; ~ is a half space. */
  private fun said(printed: String): String {
    val text = StandardText.of(printed)
    val out = StringBuilder()
    var from = 0
    for ((at, said) in SetPhrases.find(text)) {
      out.append(text, from, at.first).append(said.text)
      from = at.last + 1
    }
    return out.append(text, from, text.length).toString().replace('\u200c', '~')
  }

  @Test fun gapsAndHamzasDoNotMatter() {
    for (t in listOf("رئیس‌الوزراء", "رئیس الوزرا", "رئیس‌الوز را", "رییسالوزرا")) assertEquals("آن رئیس~لوزرا رفت", said("آن $t رفت"))
    for (t in listOf("حجةالاسلام", "حجه الاسلام", "حجت‌الاسلام")) assertEquals("حجت~لاسلام", said(t))
  }

  @Test fun theLongestWins() {
    assertEquals("رحمه~للاه", said("رحمه الله"))
    assertEquals("رحمت~للاه علیه", said("رحمه الله علیه"))
  }

  @Test fun onlyWholeWords() {
    for (t in listOf("بالکلی", "نبالطبع", "من جمله‌ای گفتم", "من جمله را گفتم")) assertEquals(StandardText.of(t).replace('\u200c', '~'), said(t))
    for (t in listOf("من‌جمله", "من جمله")) assertEquals("من~جمله او", said("$t او"))
    assertEquals("حق~سکوت~هایش و ضرب~لمثلی", said("حق‌السکوت‌هایش و ضرب المثلی"))
  }

  @Test fun everyRowHasASignForEachLetter() {
    val rows = javaClass.getResource("/phrases.tsv")!!.readText().lines().filter { it.isNotEmpty() }.map { it.split('\t') }
    for ((printed, said, signs) in rows) assertEquals(printed, said.count { it in Reader.SOUNDS }, signs.length)
  }
}
