package app.ketabgooya

import app.ketabgooya.book.Chapters
import app.ketabgooya.book.Part
import app.ketabgooya.book.SpeechText
import app.ketabgooya.book.TextFiles
import app.ketabgooya.voice.PersianTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BookTextTest {
  @Test fun footnoteMarksGoAway() {
    assertEquals("این کتاب مهم است.", SpeechText.clean("این کتاب۱ مهم (۲) است[۳]."))
    assertEquals("این واژه مهم است.", SpeechText.clean("این واژه* مهم است."))
  }

  @Test fun realNumbersStay() {
    assertEquals("در سال ۱۳۵۷ بود", SpeechText.clean("در سال ۱۳۵۷ بود"))
    assertEquals("جمعیت ۱۲۵۰۰ نفر", SpeechText.clean("جمعیت ۱۲٬۵۰۰ نفر"))
    assertEquals("صفحه ۱۲ تا ۱۵", SpeechText.clean("ص. ۱۲-۱۵"))
  }

  @Test fun persianDatesAreSaid() {
    assertEquals("روز ۱۲ مرداد ۱۴۰۲ بود", SpeechText.clean("روز ۱۴۰۲/۰۵/۱۲ بود"))
    assertEquals("روز ۱۲ مرداد ۱۴۰۲ بود", SpeechText.clean("روز ۱۲/۰۵/۱۴۰۲ بود"))
  }

  @Test fun brokenVerbPrefixIsJoined() {
    assertEquals("او می\u200cرود و نمی\u200cآید", SpeechText.clean("او می رود و نمی آید"))
  }

  @Test fun numbersBecomeWords() {
    assertEquals("بیست و پنج سال", PersianTextNormalizer.normalize("۲۵ سال"))
  }

  @Test fun utterancesAreShortAndLoseNothing() {
    val text = (1..60).joinToString(" ") { "کلمه‌ی بلند شماره‌ی دیگر" + if (it % 7 == 0) "،" else "" } + "."
    val u = SpeechText.utterances(text)
    assertTrue(u.all { it.text.length <= 160 })
    assertEquals(text.replace(" ", ""), u.joinToString("") { it.text }.replace(" ", ""))
    assertEquals(750, u.last().pauseMs)
  }

  @Test fun chaptersSplitAtHeadingsAndByLength() {
    val long = "متن ".repeat(300)
    val c = Chapters.of(listOf(Part.Title("فصل اول"), Part.Paragraph(long), Part.Title("فصل دوم"), Part.Paragraph(long)))
    assertEquals(listOf("فصل اول", "فصل دوم"), c.map { it.title })
    val big = Chapters.of(List(100) { Part.Paragraph(long) })
    assertTrue(big.size > 3)
    assertEquals("بخش ۱", big.first().title)
    assertEquals(100, big.sumOf { it.paragraphs.size })
  }

  @Test fun shortFrontMatterJoinsTheNextChapter() {
    val c = Chapters.of(listOf(Part.Title("بوف کور"), Part.Title("صادق هدایت"), Part.Paragraph("متن ".repeat(300))))
    assertEquals(1, c.size)
    assertEquals("بوف کور", c[0].title)
  }

  @Test fun txtInOldEncoding() {
    val parts = TextFiles.txt("فصل اول\nسلام دنيا".toByteArray(charset("windows-1256")))
    assertEquals(Part.Title("فصل اول"), parts[0])
    assertEquals("سلام دنيا", parts[1].text)
  }

  @Test fun htmlDropsNotesAndKeepsHeadings() {
    val parts = TextFiles.html("<html><head><title>x</title></head><body><h1>فصل&nbsp;یک</h1><p>سلام<sup>1</sup> <b>دنیا</b> &amp; ما</p><aside>پانویس</aside></body></html>")
    assertEquals(listOf(Part.Title("فصل یک"), Part.Paragraph("سلام دنیا & ما")), parts)
  }

  @Test fun epubFollowsTheSpine() {
    val f = File.createTempFile("book", ".epub")
    ZipOutputStream(f.outputStream()).use { z ->
      fun add(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
      add("META-INF/container.xml", "<container><rootfiles><rootfile full-path='OEBPS/c.opf'/></rootfiles></container>")
      add("OEBPS/c.opf", "<package><manifest><item id=\"b\" href=\"two%20x.xhtml\"/><item href=\"one.xhtml\" id=\"a\"/><item id=\"n\" href=\"nav.xhtml\" properties=\"nav\"/></manifest><spine><itemref idref=\"n\"/><itemref idref=\"a\"/><itemref idref=\"b\"/></spine></package>")
      add("OEBPS/one.xhtml", "<body><p>اول</p></body>")
      add("OEBPS/two x.xhtml", "<body><p>دوم</p></body>")
      add("OEBPS/nav.xhtml", "<body><p>فهرست</p></body>")
    }
    assertEquals(listOf("اول", "دوم"), TextFiles.epub(f).map { it.text })
    assertFalse(TextFiles.isHeading("فصل بهار آمد."))
    f.delete()
  }
}
