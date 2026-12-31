package app.ketabgooya.book

import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes the clean text of a book as an EPUB 3 file, with an EPUB 2 table of contents for old readers. */
object Epub {
  private val PIECE = Regex("^(.*)(?: \\(|، قسمت )([۰-۹]+)\\)?$")

  /** Chapters as printed: those cut in pieces for the sake of the audio are whole again. */
  fun whole(chapters: List<Chapter>): List<Chapter> {
    val out = mutableListOf<Chapter>()
    var piece = 0
    for (c in chapters) {
      val m = PIECE.matchEntire(c.title)
      val n = m?.groupValues?.get(2)?.let { d -> d.map { it - '۰' }.fold(0) { a, b -> a * 10 + b } } ?: 0
      val title = if (m != null) m.groupValues[1] else c.title
      if (n > 1 && n == piece + 1 && out.last().title == title) out += out.removeAt(out.size - 1).let { it.copy(paragraphs = it.paragraphs + c.paragraphs) }
      else out += Chapter(if (n == 1) title else c.title, c.paragraphs)
      piece = n
    }
    return out
  }

  fun write(to: OutputStream, id: String, title: String, chapters: List<Chapter>, cover: ByteArray?) = ZipOutputStream(to).use { zip ->
    fun add(name: String, data: ByteArray, plain: Boolean = false) {
      val e = ZipEntry(name)
      if (plain) e.apply { method = ZipEntry.STORED; size = data.size.toLong(); crc = CRC32().run { update(data); value } }
      zip.putNextEntry(e)
      zip.write(data)
      zip.closeEntry()
    }
    fun add(name: String, text: String) = add(name, text.trimIndent().toByteArray())

    val list = whole(chapters)
    val persian = list.any(Chapter::persian)
    val dir = if (persian) "rtl" else "ltr"
    val name = clean(title)
    fun file(i: Int) = "chapter-${i + 1}.xhtml"
    add("mimetype", "application/epub+zip".toByteArray(), plain = true)  // has to be first and not compressed
    add("META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?>
      <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
    add("book/style.css", "body{line-height:1.9;margin:0 5%}p{margin:0;text-indent:1.4em;text-align:justify}h1{font-size:1.4em;text-align:center;margin:2em 0 1.5em}h1+p{text-indent:0}")
    if (cover != null) add("book/cover.png", cover)
    for ((i, c) in list.withIndex()) {
      val body = if (c.paragraphs.firstOrNull()?.take(80) == c.title) c.paragraphs.drop(1) else c.paragraphs
      add("book/${file(i)}", page(c.title, "<h1>${clean(c.title)}</h1>\n" + body.joinToString("\n") { "<p>${clean(it)}</p>" }, c.persian))
    }
    add("book/nav.xhtml", page(title, "<nav epub:type=\"toc\"><h1>فهرست</h1><ol>" + list.withIndex().joinToString("") { (i, c) -> "<li><a href=\"${file(i)}\">${clean(c.title)}</a></li>" } + "</ol></nav>"))
    add("book/toc.ncx", """<?xml version="1.0" encoding="UTF-8"?>
      <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head><meta name="dtb:uid" content="urn:uuid:$id"/></head><docTitle><text>$name</text></docTitle><navMap>""" +
      list.withIndex().joinToString("") { (i, c) -> "<navPoint id=\"n$i\" playOrder=\"${i + 1}\"><navLabel><text>${clean(c.title)}</text></navLabel><content src=\"${file(i)}\"/></navPoint>" } + "</navMap></ncx>")
    val now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
    add("book/book.opf", """<?xml version="1.0" encoding="UTF-8"?>
      <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id" xml:lang="${if (persian) "fa" else "en"}" dir="$dir"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
      <dc:identifier id="id">urn:uuid:$id</dc:identifier><dc:title>$name</dc:title><dc:language>${if (persian) "fa" else "en"}</dc:language><meta property="dcterms:modified">$now</meta>""" +
      (if (cover != null) "<meta name=\"cover\" content=\"cover\"/>" else "") + "</metadata><manifest>" +
      (if (cover != null) "<item id=\"cover\" href=\"cover.png\" media-type=\"image/png\" properties=\"cover-image\"/>" else "") +
      "<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>" +
      list.indices.joinToString("") { "<item id=\"c$it\" href=\"${file(it)}\" media-type=\"application/xhtml+xml\"/>" } +
      "</manifest><spine toc=\"ncx\" page-progression-direction=\"$dir\">" + list.indices.joinToString("") { "<itemref idref=\"c$it\"/>" } + "</spine></package>")
  }

  private fun page(title: String, body: String, persian: Boolean = true) = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" ${if (persian) "xml:lang=\"fa\" lang=\"fa\" dir=\"rtl\"" else "dir=\"ltr\""}><head><title>${clean(title)}</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
<body>$body</body></html>"""

  /** Text that is safe in XML: what a broken PDF gives may hold characters that XML forbids. */
  private fun clean(s: String) = buildString {
    var i = 0
    while (i < s.length) {
      val c = s.codePointAt(i)
      i += Character.charCount(c)
      when {
        c == '&'.code -> append("&amp;")
        c == '<'.code -> append("&lt;")
        c == '>'.code -> append("&gt;")
        c == '"'.code -> append("&quot;")
        c < 32 -> append(' ')
        c in 0xD800..0xDFFF || c == 0xFFFE || c == 0xFFFF -> {}
        else -> appendCodePoint(c)
      }
    }
  }
}
