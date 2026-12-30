package app.ketabgooya

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A book in the shared folder. */
data class Sample(val id: String, val title: String, val file: String)

/**
 * The sample books: whatever PDF, EPUB and TXT files are in a public Google Drive folder, read without an account.
 * With Improve.kt, which is off, this is the only code in the app that goes online, and only when the reader opens the sample books. It sends nothing about the reader or their books.
 */
object Samples {
  private const val FOLDER = "14qjCr4aXt2-qN3AIsE5lmtGQnmuPVrkU"

  fun list(): List<Sample> = open("https://drive.google.com/embeddedfolderview?id=$FOLDER") { c -> parse(c.inputStream.use { it.readBytes() }.decodeToString()) }

  /** Copies the book to a file. [progress] gets the share that is here, and may throw to stop. */
  fun download(sample: Sample, to: File, progress: (Float) -> Unit) =
    // confirm=t: also for big files, for which Google shows a page with a question first
    open("https://drive.usercontent.google.com/download?id=${sample.id}&export=download&confirm=t") { c ->
      if (c.contentType.orEmpty().startsWith("text/html")) throw IOException("a page came in place of the book")
      val size = c.contentLengthLong
      var got = 0L
      c.inputStream.use { i ->
        to.outputStream().use { o ->
          val part = ByteArray(1 shl 16)
          while (true) {
            val n = i.read(part)
            if (n < 0) break
            o.write(part, 0, n)
            got += n
            progress(if (size > 0) got.toFloat() / size else 0f)
          }
        }
      }
      if (size > 0 && got != size) throw IOException("only $got of $size bytes came")
    }

  private fun <T> open(url: String, use: (HttpURLConnection) -> T): T {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15_000
    c.readTimeout = 30_000
    try {
      if (c.responseCode != 200) throw IOException("answer ${c.responseCode}")
      return use(c)
    } finally {
      c.disconnect()
    }
  }

  /** The books on Google's page for a folder. Throws when it is another kind of page, so that this is not taken for an empty folder. */
  fun parse(page: String): List<Sample> {
    if ("flip-entries" !in page) throw IOException("not the page of a folder")
    return page.split("id=\"entry-").drop(1).mapNotNull { e ->
      val id = e.substringBefore('"')
      val file = TITLE.find(e)?.groupValues?.get(1)?.let(::plain)?.trim() ?: return@mapNotNull null
      if (!ID.matches(id) || file.substringAfterLast('.', "").lowercase() !in KINDS) null else Sample(id, Library.title(file), file)
    }
  }

  private fun plain(s: String) = MARK.replace(s) { m ->
    when (val name = m.groupValues[1]) {
      "amp" -> "&"
      "lt" -> "<"
      "gt" -> ">"
      "quot" -> "\""
      else -> name.drop(1).toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: m.value
    }
  }

  private val KINDS = setOf("pdf", "epub", "txt")
  private val ID = Regex("[\\w-]+")
  private val TITLE = Regex("flip-entry-title\">([^<]*)<")
  private val MARK = Regex("&(amp|lt|gt|quot|#[0-9]{1,7});")
}
