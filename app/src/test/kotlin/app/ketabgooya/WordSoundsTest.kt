package app.ketabgooya

import app.ketabgooya.voice.Spelling
import app.ketabgooya.voice.WordSounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** No model needed: what the model said for sentences of our own is kept in a file, with what the table should make of it. */
class WordSoundsTest {
  private val sounds = File("src/main/assets/models/words.tsv").useLines { WordSounds(it) }
  private fun fix(written: String, said: String) = sounds.repair(written.split(' '), said.split(' ')).joinToString(" ")

  @Test fun sameAsTheMeasuredOne() {
    val rows = javaClass.getResource("/word-sounds.tsv")!!.readText().lines().filter { it.isNotBlank() }.map { it.split('\t') }
    assertEquals(89, rows.size)
    for ((written, said, right) in rows) assertEquals(written, right.replace(" ", ""), fix(written, said).replace(" ", ""))
  }

  @Test fun noEzafeThatNobodySays() {
    assertEquals("ketAb rA xAnd", fix("کتاب را خواند", "ketAb rA-ye xAnd"))
    assertEquals("dust va hamrAh", fix("دوست و همراه", "dust-e va hamrAh"))
    assertEquals("?in ketAb", fix("این کتاب", "?in-e ketAb"))
    assertEquals("barA-ye ?u", fix("برای او", "barAye-ye ?u"))
    assertEquals("ketAb-e man", fix("کتاب من", "ketAb-e man"))
  }

  @Test fun commonWordsAreSaidTheUsualWay() {
    assertEquals("kenAr-e panjare neSast", fix("کنار پنجره نشست", "kenAre-ye panjare neSast"))
    assertEquals("muhA-ye siyAhaS", fix("موهای سیاهش", "muhAye siyAhaS"))
  }

  @Test fun theEzafeStaysTheModels() {
    assertEquals("ketAb", fix("کتاب", "ketAb"))
    assertEquals("ketAb-e xub", fix("کتاب خوب", "ketAb-e xub"))
  }

  @Test fun unknownWordsStay() {
    assertEquals("zarqAmpur ?Amad", fix("ضرغامپور آمد", "zarqAmpur ?Amad"))
    assertEquals("a b c", sounds.repair(listOf("کتاب"), listOf("a", "b", "c")).joinToString(" "))
  }

  @Test fun wordsSaidAsTwoKeepTheirSpace() {
    assertEquals(listOf("?a?sAb xordkon", "?ast"), sounds.repair(listOf("اعصاب‌خردکن", "است"), listOf("?a?sAb", "xordkon", "?ast")))
    assertEquals(listOf("yek nafar", "kAfi", "nabud"), sounds.repair(listOf("یکنفر", "کافی", "نبود"), listOf("yek", "nafar", "kAfi", "nabud")))
    assertEquals(listOf("panjare", "be"), sounds.repair(listOf("پنجره", "به"), listOf("panjarebe")))
  }

  @Test fun lettersAllowTheirSounds() {
    assertEquals(true, Regex(Spelling.fits("کتاب")!!).matches("ketAb"))
    assertEquals(false, Regex(Spelling.fits("کتاب")!!).matches("kotob"))
    assertNull(Spelling.fits("book"))
  }
}
