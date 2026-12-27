package app.ketabgooya

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class SamplesTextTest {
  private fun entry(id: String, name: String) =
    """<div class="flip-entry" id="entry-$id" tabindex="0"><a href="https://drive.google.com/file/d/$id/view"><img alt="PDF"/><div class="flip-entry-title">$name</div></a></div>"""

  @Test fun theBooksOfAFolder() {
    val page = """<div class="flip-entries">""" + entry("a-1_B", "نامه‌ی_ناخدا.pdf") + entry("b2", "Q&amp;A &#39;x&#39;.EPUB") + entry("c3", "a folder") + entry("d4", "photo.jpg") + "</div>"
    assertEquals(listOf(Sample("a-1_B", "نامه‌ی ناخدا", "نامه‌ی_ناخدا.pdf"), Sample("b2", "Q&A 'x'", "Q&A 'x'.EPUB")), Samples.parse(page))
    assertEquals(emptyList<Sample>(), Samples.parse("""<div class="flip-entries"></div>"""))
  }

  @Test fun anotherPageIsNotAnEmptyFolder() {
    assertThrows(IOException::class.java) { Samples.parse("<html>Sign in</html>") }
  }
}
