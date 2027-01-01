package app.ketabgooya

import app.ketabgooya.book.Gaps
import app.ketabgooya.book.Part
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Gaps between words that an old print has lost. Skipped without its model. */
class GapsTest {
  private fun mend(vararg rows: Pair<String, String>) {
    val file = File("src/main/assets/models/gaps.onnx")
    assumeTrue(file.exists())
    Gaps(file, 2).use { g -> for ((read, right) in rows) assertEquals(right, g.mend(read)) }
  }

  @Test fun oldPrintsGetTheirGapsBack() = mend(
    "مرد دررا باز\u200cکرد و به\u200cخیابان نگاه\u200cکرد." to "مرد در را باز کرد و به خیابان نگاه کرد.",
    "صدسال\u200cپیش در\u200cاین شهر چیزی جز\u200cخاک نبود." to "صد سال پیش در این شهر چیزی جز خاک نبود.",
    "کسی\u200cکه دیشب آمده\u200cبود، هیچ\u200cحرفی نزد\u200cو رفت." to "کسی که دیشب آمده بود، هیچ حرفی نزد و رفت.",
  )

  /** What old books print as one word. */
  @Test fun oldSpellingsAreParted() = mend("بشاه گفتندکه سپاه\u200cدشمن ازرود گذشته است." to "به شاه گفتند که سپاه دشمن از رود گذشته است.")

  @Test fun aCleanTextStaysAsItIs() {
    val clean = listOf(
      "آن\u200cها سال\u200cها در یک خانه\u200cی کوچک زندگی می\u200cکردند و کسی نمی\u200cدانست چرا.",
      "«بیا برویم!» گفت و در را بست؛ ساعت ۱۰:۳۰ بود.",
      "جان آهسته پرسید: «کِی برمی\u200cگردی؟»",
      "",
      "و",
    )
    mend(*clean.map { it to it }.toTypedArray())
  }

  /** The network sees only that a letter is English or a figure, not which one. */
  @Test fun englishAndNumbersAreLeftAlone() {
    val s = "نوشته بود: in which case it would not listen to him, and it would be different from it. سال ۱۳۶۱ با ۲۵۰ صفحه چاپ شد."
    mend(s to s)
  }

  @Test fun aBookThatCameAsTextIsMendedToo() {
    assumeTrue(File("src/main/assets/models/gaps.onnx").exists())
    val parts = Gaps.mend(listOf(Part.Title("فصل اول"), Part.Paragraph("باو گفتم که بخانه برمیگردم و او هم میخندید.")), File("src/main/assets/models"))
    assertEquals(listOf("فصل اول", "به او گفتم که به خانه برمی\u200cگردم و او هم می\u200cخندید."), parts.map { it.text })
  }

  /** Longer than what the network sees at once. */
  @Test fun aLongParagraphIsReadInParts() {
    val s = "مرد در را باز کرد و به خیابان نگاه کرد."
    mend(List(40) { s.replace("در را", "دررا") }.joinToString(" ") to List(40) { s }.joinToString(" "))
  }
}
