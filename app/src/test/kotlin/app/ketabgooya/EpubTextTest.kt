package app.ketabgooya

import app.ketabgooya.book.Chapter
import app.ketabgooya.book.Epub
import app.ketabgooya.book.TextFiles
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

class EpubTextTest {
  private val chapters = listOf(
    Chapter("فصل اول (۱)", listOf("فصل اول", "سلام <دنیا> & \"ما\"")), Chapter("فصل اول (۲)", listOf("ادامه\u0001 دارد")),
    Chapter("فصل دوم", listOf("فصل دوم", "پایان")), Chapter("بخش ۳", listOf("بی‌عنوان")),
  )

  @Test fun piecesOfAChapterAreJoined() {
    assertEquals(listOf("فصل اول", "فصل دوم", "بخش ۳"), Epub.whole(chapters).map { it.title })
    assertEquals(3, Epub.whole(chapters)[0].paragraphs.size)
    // a printed title that ends like a piece is left alone
    assertEquals(listOf("نامه (۲)"), Epub.whole(listOf(Chapter("نامه (۲)", listOf("متن")))).map { it.title })
  }

  @Test fun writtenBookIsValidAndReadsBack() {
    val f = System.getenv("EPUB_OUT")?.let(::File) ?: File.createTempFile("book", ".epub")
    f.outputStream().use { Epub.write(it, "4b8c7f0e-0000-4000-8000-000000000001", "نام & <کتاب>", chapters, null) }
    ZipFile(f).use { z ->
      val first = z.entries().nextElement()
      assertEquals("mimetype" to ZipEntry.STORED, first.name to first.method)
      val xml = DocumentBuilderFactory.newInstance().apply { setAttribute("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }.newDocumentBuilder()
      for (e in z.entries()) if (e.name.substringAfterLast('.') in setOf("xml", "xhtml", "opf", "ncx")) xml.parse(z.getInputStream(e))
    }
    assertEquals(listOf("فصل اول", "سلام <دنیا> & \"ما\"", "ادامه دارد", "فصل دوم", "پایان", "بخش ۳", "بی‌عنوان"), TextFiles.epub(f).map { it.text })
    if (System.getenv("EPUB_OUT") == null) f.delete()
  }
}
