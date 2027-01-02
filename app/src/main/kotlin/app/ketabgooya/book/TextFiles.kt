package app.ketabgooya.book

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.ZipFile

/** Plain text and EPUB books. PDFs go through [PdfBook]. */
object TextFiles {
  private const val MAX_ENTRY = 20 * 1024 * 1024  // one EPUB page; a bigger one is broken or hostile

  fun txt(bytes: ByteArray): List<Part> {
    val text = decode(bytes).replace("\r\n", "\n").replace('\r', '\n')
    val lines = text.split('\n').map { it.trim() }
    // a file with blank lines uses them between paragraphs and wraps lines inside; without them each line is one
    val blocks = if (lines.count { it.isEmpty() } > lines.size / 20) {
      text.split(Regex("\\n\\s*\\n")).map { it.replace('\n', ' ').trim() }
    } else lines
    return blocks.filter { it.isNotEmpty() }.map { if (isHeading(it)) Part.Title(it) else Part.Paragraph(it) }
  }

  private val HEADING = Regex("^(فصل|بخش|باب|گفتار|(مقدمه|دیباچه)([\u200c ]ی|ٔ)?|پیش[\u200c ]?گفتار|chapter|part|prologue|epilogue)(\\s|$|:)", RegexOption.IGNORE_CASE)

  fun isHeading(s: String) = s.length <= 60 && HEADING.containsMatchIn(s) && s.last() !in ".،؛!؟?"

  private val NUMBERED = Regex(
    "(فصل|بخش|باب|گفتار|قسمت)[\\s\u200c]+([0-9۰-۹٠-٩]{1,3}|یک|دو|سه|چهار|پنج|شش|هفت|هشت|نه|ده|اول|نخست|یکم|آخر|" +
      "((بیست|سی|چهل|پنجاه) و )?(یکم|دوم|سوم|چهارم|پنجم|ششم|هفتم|هشتم|نهم)|(یاز|دواز|سیز|چهار|پانز|شانز|هف|هج|نوز)?دهم|بیستم|سی[\u200c ]?ام|چهلم|پنجاهم)",
  )

  /** A line that can only be a chapter's heading, even on a printed page whose layout does not show it. */
  fun isNumberedHeading(s: String) = NUMBERED.matches(s.trim())

  fun decode(bytes: ByteArray): String {
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE).drop(1)
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE).drop(1)
    return try {
      Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (e: CharacterCodingException) {
      String(bytes, Charset.forName("windows-1256"))  // old Persian and Arabic text files
    }
  }

  fun epub(file: File): List<Part> = ZipFile(file).use { zip ->
    fun read(name: String): String? {
      val entry = zip.getEntry(name) ?: return null
      val bytes = zip.getInputStream(entry).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
          val n = input.read(buffer)
          if (n < 0) break
          require(out.size() + n <= MAX_ENTRY) { "EPUB page too large" }
          out.write(buffer, 0, n)
        }
        out.toByteArray()
      }
      return decode(bytes)
    }
    val container = requireNotNull(read("META-INF/container.xml")) { "not an EPUB" }
    val opfPath = requireNotNull(Regex("full-path\\s*=\\s*[\"']([^\"']+)").find(container)) { "EPUB without a package file" }.groupValues[1]
    val opf = requireNotNull(read(opfPath)) { "EPUB without a package file" }
    val base = opfPath.substringBeforeLast('/', "")
    val items = Regex("<(?:\\w+:)?item\\s[^>]*>").findAll(opf).associate { m -> attribute(m.value, "id") to m.value }
    val spine = Regex("<(?:\\w+:)?itemref\\s[^>]*>").findAll(opf).filter { attribute(it.value, "linear") != "no" }.mapNotNull { items[attribute(it.value, "idref")] }
    spine.filter { "nav" !in (attribute(it, "properties") ?: "").split(' ') }
      .mapNotNull { attribute(it, "href") }
      .mapNotNull { read(resolve(base, it)) }
      .flatMap { html(it) }.toList()
  }

  private fun attribute(tag: String, name: String): String? =
    Regex("\\s$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").find(tag)?.let { m -> entities(m.groupValues[1].ifEmpty { m.groupValues[2] }) }

  private fun resolve(base: String, href: String): String {
    val path = java.net.URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8")
    val out = mutableListOf<String>()
    for (s in (if (base.isEmpty()) path else "$base/$path").split('/')) when (s) {
      "", "." -> {}
      ".." -> out.removeLastOrNull()
      else -> out += s
    }
    return out.joinToString("/")
  }

  private val SKIPPED = Regex("(?is)<!--.*?-->|<\\?.*?\\?>|<![a-z][^>]*>|<(head|script|style|sup|aside|nav|table)\\b[^>]*>.*?</\\1\\s*>")
  private val TAG = Regex("<(/?)([A-Za-z][A-Za-z0-9:]*)[^>]*>")
  private val BLOCKS = setOf("p", "div", "li", "blockquote", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6", "tr", "body", "dd", "dt")

  /** The paragraphs and headings of an XHTML page. Notes (`aside`, `sup`) and tables are left out. */
  fun html(source: String): List<Part> {
    val s = SKIPPED.replace(source, " ")
    val out = mutableListOf<Part>()
    val text = StringBuilder()
    var heading = false

    fun flush() {
      val t = entities(text.toString()).replace(Regex("[\\s\\u00a0]+"), " ").trim()
      if (t.isNotEmpty()) out += if (heading || isHeading(t)) Part.Title(t) else Part.Paragraph(t)
      text.clear()
    }
    var at = 0
    for (m in TAG.findAll(s)) {
      text.append(s, at, m.range.first)
      at = m.range.last + 1
      val name = m.groupValues[2].lowercase()
      if (name == "br") text.append(' ')
      if (name in BLOCKS) {
        flush()
        heading = m.groupValues[1].isEmpty() && name in setOf("h1", "h2", "h3")
      }
    }
    text.append(s, at, s.length)
    flush()
    return out
  }

  private val ENTITY = Regex("&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|[A-Za-z]{2,8});")
  private val NAMED = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "zwnj" to "\u200c", "zwj" to "\u200d",
    "laquo" to "«", "raquo" to "»", "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’",
    "ldquo" to "“", "rdquo" to "”", "shy" to "", "rlm" to "", "lrm" to "",
  )

  fun entities(s: String): String = ENTITY.replace(s) { m ->
    val e = m.groupValues[1]
    val code = if (e.startsWith("#x")) e.drop(2).toInt(16) else if (e.startsWith("#")) e.drop(1).toInt() else null
    when {
      code == null -> NAMED[e] ?: m.value
      Character.isValidCodePoint(code) -> String(Character.toChars(code))
      else -> ""
    }
  }
}
