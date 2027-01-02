package app.ketabgooya

import app.ketabgooya.voice.Breath
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.Reader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Where a person would pause. Skipped without its model. */
class BreathTest {
  private val dir = File("src/main/assets/models")

  private fun <T> reader(use: (Reader) -> T): T {
    assumeTrue(File(dir, "reader.onnx").exists() && File(dir, "breath.onnx").exists())
    return Reader(dir, 2).use(use)
  }

  /** Sentences of our own: `text<TAB>chance chance …`, as the Python that the network was measured with answers (`breath.py` in ketab-voice). */
  @Test fun sameAsTheMeasuredOne() = reader { r ->
    for (row in javaClass.getResource("/pauses.tsv")!!.readText().lines().filter { it.isNotBlank() }) {
      val (text, right) = row.split('\t')
      val ends = text.split(' ').runningFold(-1) { at, w -> at + 1 + w.length }.drop(1)
      val chances = r.clauses(text).flatten().map { it.pause ?: 0.0 }
      assertEquals(text, ends.size, chances.size)
      right.split(' ').map(String::toDouble).zip(chances).forEach { (a, b) -> assertTrue("$text: $a, here $b", kotlin.math.abs(a - b) < 0.05 || b == 0.0) }  // none after an ezafe
    }
  }

  @Test fun whereMostPeoplePauseTheVoiceGetsAComma() = reader { r ->
    fun bare(s: String) = s.filter { it.isLetter() || it in " ،." }
    assertEquals("کسی که دیروز به خانهی ما آمده بود، برادر بزرگ همسایهی قدیمی مادرم بود.", bare(r.marked("کسی که دیروز به خانه‌ی ما آمده بود برادر بزرگ همسایه‌ی قدیمی مادرم بود.")))
  }

  /** «…» around a name is no reason to stop. */
  @Test fun quotationMarksAloneAreNoPause() = reader { r ->
    val s = "شب را در «اشرف» مانده و صبح زود به طرف «ساری» راندیم."
    assertEquals(1, r.clauses(s).size)
    assertEquals(2, r.clauses("گفت: «من هم می‌آیم.»").size)
    assertTrue(r.marked(s), r.marked(s).none { it in "«»" })
  }

  @Test fun theCheckerKnowsWhereNobodyPauses() {
    assumeTrue(File(dir, "reader.onnx").exists() && File(dir, "breath.onnx").exists())
    FrontEnd(Reader(dir, 2), { emptyMap() }) { EnglishPhonemizer(emptyMap()) }.use { f ->
      val words = f.clauses("کسی که دیروز به خانه‌ی ما آمده بود برادر بزرگ همسایه‌ی قدیمی مادرم بود.", together = true).single().split(' ')
      assertEquals(listOf(FrontEnd.TOGETHER, FrontEnd.BREATH), listOf("barAdar-e", "bud").map { w -> words.first { it.startsWith(w) }.last() })
      assertTrue(Breath.NEVER < Breath.SURE)
    }
  }
}
