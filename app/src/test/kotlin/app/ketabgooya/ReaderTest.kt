package app.ketabgooya

import app.ketabgooya.voice.Reader
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The vowel reader. Skipped without its model. The same signs as in Python: `reader_export.py` in ketab-voice. */
class ReaderTest {
  private val dir = File("src/main/assets/models")

  private fun said(vararg texts: String): List<String> {
    assumeTrue(File(dir, "reader.onnx").exists())
    return Reader(dir, 2).use { r -> texts.map { t -> r.clauses(t).joinToString(" | ") { c -> c.joinToString(" ") { it.said } } } }
  }

  @Test fun signsBecomeSounds() {
    assertEquals("xAne-ye", Reader.said("خانه".toList(), listOf(9, 0, 8, 7)))
    assertEquals("kenAr-e", Reader.said("کنار".toList(), listOf(11, 8, 1, 11)))
    assertEquals("pA-ye", Reader.said("پای".toList(), listOf(8, 1, 11)))
    assertEquals("xAne-ye", Reader.said("خانهی".toList(), listOf(9, 0, 11, 0, 11)))
    assertEquals("bannA", Reader.said("بنا".toList(), listOf(10, 16, 1)))
    assertEquals("hatman", Reader.said("حتما".toList(), listOf(10, 8, 8, 2)))
    assertEquals("?o", Reader.said("و".toList(), listOf(13)))
  }

  @Test fun theSentenceTellsHowToRead() {
    assertEquals(listOf("pedarbozorgaS sAl-e piS mord", "?An mard kolAh dASt"), said("پدربزرگش سال پیش مرد.", "آن مرد کلاه داشت."))
    assertEquals(listOf("gol-e sorx rA be man dAd | va raft", "kafShAyaS por ?az gel bud"), said("گل سرخ را به من داد، و رفت.", "کفش‌هایش پر از گل بود."))
    assertEquals(listOf("bannA divAr rA xarAb kard"), said("بنا دیوار را خراب کرد."))
  }
}
