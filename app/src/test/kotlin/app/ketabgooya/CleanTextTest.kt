package app.ketabgooya

import app.ketabgooya.book.Cleaner
import app.ketabgooya.book.Paragraphs
import io.github.saeidh.ketab.core.book.BookRenderer
import io.github.saeidh.ketab.core.book.Line
import io.github.saeidh.ketab.core.book.Page
import io.github.saeidh.ketab.core.book.Role
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CleanTextTest {
  private fun line(text: String, y: Int, x0: Int = 100, x1: Int = 900, start: Boolean = false) =
    Line(intArrayOf(x0, y, x1, y + 30), text, text, Role.BODY, start)

  private fun page(vararg l: Line, rules: List<DoubleArray> = emptyList()) =
    Page("p", 1000, 1500, l.toList(), l.indices.toList(), emptyList(), emptyList(), rules = rules)

  private fun heard(pages: List<Page>): List<String> {
    Cleaner.mark(pages)
    Paragraphs.mend(pages)
    return BookRenderer().render(pages).flatten().mapNotNull(app.ketabgooya.book.PdfBook::part).map { it.toString() }
  }

  /** The app and the training scripts must see the same facts and come to the same answers. */
  @Test fun sameAnswersAsInTraining() {
    val text = System.getenv("CLEANER_PARITY")?.let { File(it).readText() }
      ?: javaClass.getResource("/cleaner-answers.json")!!.readText()
    val books = JSONArray(text)
    var lines = 0
    for (b in 0 until books.length()) {
      val name = books.getJSONObject(b).getString("book")
      val saved = books.getJSONObject(b).getJSONArray("pages").let { a -> List(a.length()) { a.getJSONObject(it) } }
      val pages = saved.map(::load)
      for ((p, x) in saved.zip(Cleaner.facts(pages))) {
        val want = p.getJSONArray("facts")
        assertEquals(want.length(), x.size)
        for (k in x.indices) {
          val w = want.getJSONArray(k)
          for (q in x[k].indices) assertEquals("$name page ${p.getInt("page")} line $k fact $q", w.getDouble(q), x[k][q].toDouble(), 2e-3)
        }
        assertEquals("$name ${p.getInt("page")}", p.getJSONArray("kinds").toString(), Cleaner.decide(Cleaner.net(x)).joinToString(",", "[", "]"))
        lines += x.size
      }
    }
    assertTrue(lines > 100)
  }

  private fun load(p: JSONObject): Page {
    val l = p.getJSONArray("lines").let { a -> List(a.length()) { a.getJSONObject(it) } }.map {
      val b = it.getJSONArray("box")
      Line(IntArray(4) { q -> b.getInt(q) }, it.getString("text"), "")
    }
    val r = p.getJSONArray("rules").let { a -> List(a.length()) { k -> DoubleArray(3) { a.getJSONArray(k).getDouble(it) } } }
    return Page("", p.getInt("w"), p.getInt("h"), l, l.indices.toList(), emptyList(), emptyList(), rules = r)
  }

  private val words = "در آن روزگار مردم شهر هر صبح به بازار می‌رفتند و خبرهای تازه را از هم می‌پرسیدند".split(" ")
  private fun filler(k: Int) = List(12) { words[(k * 5 + it) % words.size] }.joinToString(" ")

  /** Pages whose last sentence goes on over the page, with a header, a page number and a footnote between its halves. */
  private fun book(n: Int, end: String, short: Boolean, next: String, indent: Boolean) = (0 until n).map { i ->
    val body = Array(20) { k -> line(filler(i * 20 + k), 200 + 50 * k) }
    body[0] = line(next + " " + filler(7 * i + 3), 200, x1 = if (indent) 860 else 900, start = true)  // the page rules take every first line for a new paragraph here
    body[19] = line(filler(3 * i + 1).takeIf { !short }.orEmpty() + " " + end, 1150, x0 = if (short) 600 else 100)
    page(
      line("سفرنامهٔ شهر", 60, 420, 580), *body, line("۱- نگاه کنید به کتاب دیگر همین نویسنده، ص ۴۵.", 1290, 400),
      line("${"۰۱۲۳۴۵۶۷۸۹"[2]}${"۰۱۲۳۴۵۶۷۸۹"[i]}", 1420, 480, 520), rules = listOf(doubleArrayOf(0.6, 0.9, 0.83)),
    )
  }

  @Test fun aQuotationSetInIsOneParagraph() {
    val quote = listOf(200, 202, 198, 500, 201, 640).mapIndexed { i, x0 -> line("سطر نقل قول شماره $i", 400 + 50 * i, x0, 800, true) }
    val p = page(line("متن کتاب", 200, 100, 900), line("که تا لبه می‌رود", 250, 100, 900), *quote.toTypedArray())
    Paragraphs.mend(listOf(p))
    assertEquals(listOf(true, false, false, false, true, false), quote.map { it.start })  // new only after the short line
    val said = List(4) { line("«گفت و گو $it.»", 400 + 50 * it, 200, 800, true) }
    Paragraphs.mend(listOf(page(line("متن کتاب", 200), line("که تا لبه می‌رود", 250), *said.toTypedArray())))
    assertTrue(said.all { it.start })
    val talk = listOf(200, 500, 640, 400, 720).mapIndexed { i, x0 -> line("گفت و گو $i", 400 + 50 * i, x0, 850, true) }
    Paragraphs.mend(listOf(page(line("متن کتاب", 200, 100, 900), *talk.toTypedArray())))
    assertTrue(talk.all { it.start })
  }

  @Test fun theColumnBesideAPictureIsNotCutAtEveryLine() {
    val column = listOf(500 to 860, 501 to 900, 499 to 899, 502 to 900, 500 to 901, 760 to 900, 500 to 861, 501 to 900, 500 to 900, 499 to 899)
      .mapIndexed { i, (x0, x1) -> line("سطر شماره $i و", 200 + 50 * i, x0, x1, true) }
    val below = List(8) { line("سطر پایین شماره $it و", 700 + 50 * it) }
    Paragraphs.mend(listOf(page(*column.toTypedArray(), *below.toTypedArray())))
    assertEquals(listOf(0, 6), column.indices.filter { column[it].start })  // those that are set in
    assertTrue(below.none { it.start })
  }

  @Test fun anEnglishSentenceIsNotCutAtTheEndOfALine() {
    val english = listOf("More people who had gone to the edge of the", "village never came back.", "Nobody asked. Then", "Peter wrote a letter")
      .mapIndexed { i, t -> line(t, 300 + 50 * i, 100, 420 + 9 * t.length, true) }
    Paragraphs.mend(listOf(page(line("متن کتاب", 200), line("که تا لبه می‌رود:", 250), *english.toTypedArray())))
    assertEquals(listOf(true, false, true, true), english.map { it.start })
  }

  @Test fun shortQuotationsInARowKeepTheirLinesTogether() {
    val quotes = listOf(100 to "اگر آیندگان مانند اکنونیان باشند و اگر", 240 to "توفیر داشته باشند نگرانی‌اش بی‌معنی می‌شود.", 100 to "دو، ناپدید شدن آدم‌هایی که", 250 to "نارضایتی حزب را فراهم آورده بودند رایج‌تر بود.", 100 to "پایان")
      .mapIndexed { i, (x0, t) -> line(t, 300 + 50 * i, x0, 800, true) }
    Paragraphs.mend(listOf(page(line("متن کتاب", 200), line("که تا لبه می‌رود.", 250), *quotes.toTypedArray())))
    assertEquals(listOf(true, false, true, false, true), quotes.map { it.start })
  }

  @Test fun twoLinesOfALetterAtTheFootOfAPage() {
    val next = line("سه چهار روزه تمام بشود", 350, 100, 800, true)
    Paragraphs.mend(listOf(page(line("متن کتاب", 200), line("که تا لبه می‌رود.", 250), line("خیال می‌کرد کارش شاید", 300, 100, 800, true), next)))
    assertTrue(!next.start)
  }

  @Test fun aHeaderUnderAStampIsFoundByItsPageNumber() {
    val heads = List(3) { line("۱۲${it + 2} / نام کتاب", 90, 700, 900, true) }
    val pages = heads.map { page(it, line("متن کتاب", 200, 100, 900), line("که ادامه دارد", 250, 100, 900)) }
    Cleaner.mark(pages)
    assertTrue(heads.all { it.role == Role.HEADER })
    assertEquals(6, pages.sumOf { p -> p.lines.count { it.role == Role.BODY } })
  }

  @Test fun aHeaderIsFoundByItsTwin() {
    val text = listOf("باران از سر شب می‌بارید", "مریم پنجره را بست و نشست", "نامه هنوز روی میز بود", "صدای در از پایین آمد", "کسی آرام بالا می‌آمد", "او چراغ را برداشت")
    val heads = List(3) { if (it == 1) null else line("قلعه حیوانات", 90, 700, 900, true) }
    val pages = heads.mapIndexed { i, h -> page(*listOfNotNull(line("WWW.AEL.AF", 40, 400, 600), h, line(text[2 * i], 200, 100, 900), line(text[2 * i + 1], 250, 100, 900)).toTypedArray()) }
    Cleaner.mark(pages)
    assertTrue(heads.all { it == null || it.role == Role.HEADER })
    assertEquals(6, pages.sumOf { p -> p.lines.count { it.role == Role.BODY } })
  }

  @Test fun aSentenceGoesOnOverThePage() {
    val t = heard(book(6, "او آهسته به سوی پنجرهٔ بزرگ۱", false, "رفت و بیرون را نگاه کرد", false)).joinToString("\n")
    assertEquals(t, 5, Regex("پنجرهٔ بزرگ رفت و بیرون").findAll(t).count())
    for (junk in listOf("سفرنامهٔ شهر", "نگاه کنید", "۲۳")) assertTrue("$junk is read aloud", junk !in t)
  }

  @Test fun aNoteNumberBetweenTwoWordsLeavesASpace() {
    val t = heard(book(6, "او آهسته به سوی دیوار۱بلند", false, "رفت و بیرون را نگاه کرد", false)).joinToString("\n")
    assertTrue(t, "دیوار بلند رفت" in t)
  }

  @Test fun aRaisedNumberIsNeverSpoken() {  // no note on the page has this number, and a space stands before it
    val pages = book(6, "او آهسته به سوی دیوار رفت و بیرون را نگاه کرد.", false, "صبح روز بعد همه چیز عوض شده بود", true).map { p ->
      Page(p.name, p.width, p.height, p.lines.map { l ->
        if ("دیوار" !in l.text) l else Line(l.box, "سپاس ۷ و آفرین(۸)بی‌شمار، در سال ۹ و در", "", l.role, l.start, raised = "سپاس ⁷ و آفرین(⁸)بی‌شمار، در سال ۹ و در")
      }, p.order, emptyList(), emptyList(), rules = p.rules)
    }
    val t = heard(pages).joinToString("\n")
    assertTrue(t, "سپاس و آفرین بی‌شمار، در سال ۹ و در" in t)
  }

  /** As in scholarly books: what other manuscripts have, in small print on half of the page. */
  @Test fun notesThatFillHalfAPageAreNotRead() {
    fun small(text: String, y: Int) = Line(intArrayOf(100, y, 900, y + 22), text, text, Role.BODY, false)
    val body = listOf("سپاس¹ و آفرین² خدای را که این جهان", "و آن جهان³ را آفرید و ما بندگان را", "در جهان پدیدار⁴ کرد و نیک اندیشان۵ را", "پاداش برابر داشت⁶ و درود بر برگزیدگان")
      .mapIndexed { i, t -> Line(intArrayOf(100, 200 + 50 * i, 900, 230 + 50 * i), t.map { c -> "⁰¹²³⁴⁵⁶⁷⁸⁹".indexOf(c).let { if (it < 0) c else '۰' + it } }.joinToString(""), "", Role.BODY, i == 0, raised = t) }
    val notes = listOf("c -۱ ستایش، B -۲ مر، L ندارد، c -۳ جهان", "۸ ندارد، ۴- کذا فی C و L پدید، A ندارد،", "۵- B نیک اندیش، c ندارد، L و بدان را،", "۶- کذا فی جمیع نسخ، B داشته، L داشتند.").mapIndexed { i, t -> small(t, 420 + 34 * i) }
    val t = heard(listOf(page(*(body + notes).toTypedArray()))).joinToString("\n")
    assertTrue(t, "نیک اندیشان را پاداش" in t && "آفرین خدای" in t)
    for (junk in listOf("ندارد", "ستایش", "نسخ")) assertTrue("$junk is read aloud: $t", junk !in t)
  }

  @Test fun aNewParagraphOnANewPageStaysNew() {
    val t = heard(book(6, "و دیگر هیچ نگفت.", true, "صبح روز بعد همه چیز عوض شده بود و مردم", true)).joinToString("\n")
    assertTrue(Regex("نگفت\\. صبح").findAll(t).none())
  }

  @Test fun noTextFollowsAFootnote() {
    val text = floatArrayOf(.9f, .05f, .05f)
    val note = floatArrayOf(.1f, .05f, .85f)
    val unsure = floatArrayOf(.6f, .05f, .35f)
    val number = floatArrayOf(.05f, .9f, .05f)
    assertArrayEquals(intArrayOf(0, 0, 2, 2, 2, 1), Cleaner.decide(arrayOf(text, text, note, unsure, note, number)))
  }

  @Test fun aHeadingIsNotJoinedToItsParagraph() {
    val y = (0 until 14).map { 200 + 50 * it + if (it >= 6) 30 else 0 }
    val lines = y.mapIndexed { k, v -> line(if (k == 6) "شکل‌گیری طبقات جدید اجتماعی و رشد طبقهٔ متوسط در آن دوره" else filler(k), v, x0 = if (k == 6) 150 else 100) }
    Paragraphs.mend(listOf(page(*lines.toTypedArray())))
    assertEquals(listOf(6, 7), lines.indices.filter { lines[it].start })
  }

  @Test fun aDedicationIsNotJoinedToTheStory() {
    val story = Array(12) { line(filler(it), 200 + 50 * it) }
    Paragraphs.mend(listOf(page(line("تقدیم به مادرم", 500, 400, 600)), page(*story)))
    assertTrue(story[0].start)
  }
}
