package app.ketabgooya.book

import ai.onnxruntime.OrtEnvironment
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.github.saeidh.ketab.core.KetabOcr
import io.github.saeidh.ketab.core.book.Block
import io.github.saeidh.ketab.core.book.BookJob
import io.github.saeidh.ketab.core.book.BookModels
import io.github.saeidh.ketab.core.book.BookRenderer
import io.github.saeidh.ketab.core.book.BookRules
import io.github.saeidh.ketab.core.book.CoupletModel
import io.github.saeidh.ketab.core.book.EnglishReader
import java.io.File

/**
 * Reads a PDF by looking at its pages, scanned or not. Persian PDFs often carry a broken text layer (wrong letters,
 * reversed words, lost half-spaces), so the printed page is the only thing worth trusting.
 */
class PdfBook(private val pdf: File, workDir: File, models: File) : AutoCloseable {
  private val job = BookJob(workDir)
  private val gaps = lazy { File(models, "gaps.onnx").takeIf { it.exists() }?.let { Gaps(it, 1) } }
  private var sized = false

  private fun open() = PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))

  /**
   * Reads on until [draft] has a new chapter or the book ends. Pages read before are not read again.
   * [onPage] gets the pages read and the total, and may return false to stop; then this returns false.
   */
  fun read(draft: Draft, models: () -> BookModels, onPage: (Int, Int) -> Boolean): Boolean = open().use { renderer ->
    if (!sized) job.readPageSizes(pdf)
    sized = true
    val total = renderer.pageCount
    val before = draft.chapters.size
    var end = draft.nextPage
    while (!draft.complete && draft.chapters.size == before) {
      val done = end
      end = minOf(total, maxOf(end + BATCH, FIRST))
      for (i in done until end) {
        if (!onPage(i, total)) return false
        if (!job.isDone(i)) job.analyze(models(), renderer, i, pdf.path)
      }
      if (!onPage(end, total)) return false
      // The rules that find running headers and stamps compare pages with their neighbours, and a paragraph may go on
      // over the page: so the last pages wait for the next round.
      val sure = if (end == total) total else end - AHEAD
      val from = maxOf(0, draft.nextPage - BEHIND)
      val pages = (from until end).map(job::load)
      BookRules.fixBook(pages)
      Cleaner.mark(pages)
      Paragraphs.mend(pages)
      fun parts(first: Int) = BookRenderer().render(pages.drop(first - from)).take(sure - first).map { it.mapNotNull(::part) }
      val parts = parts(from).drop(draft.nextPage - from)
      val start = if (draft.nextPage > 0) 0 else FrontMatter.end(parts, sure == total) ?: continue
      // without the imprint: the last paragraph of a page is given to the page after it
      draft.add((if (start > 0) parts(start) else parts).flatten().map(::mended), sure, end == total)
    }
    return true
  }

  private fun mended(p: Part): Part {
    val g = gaps.value ?: return p
    return if (p is Part.Title) Part.Title(g.mend(p.text)) else Part.Paragraph(g.mend(p.text))
  }

  override fun close() {
    if (gaps.isInitialized()) gaps.value?.close()
  }

  companion object {
    private const val FIRST = 8  // pages before the first decision
    private const val BATCH = 4
    private const val AHEAD = 2
    private const val BEHIND = 30

    private val CONTENTS = Regex("^.{1,80}[.…]{4,}\\s*([0-9۰-۹٠-٩]{1,4}|فهرست( مطالب)?)$")  // a chapter's name, dots and its page

    /** Notes, tables, pictures, code and lists of chapters are for the eye: they are not read aloud. */
    fun part(b: Block): Part? = when (b.kind) {
      Block.Kind.HEADING -> if (CONTENTS.matches(b.text.trim())) null else Part.Title(b.text)
      Block.Kind.PARAGRAPH -> if (CONTENTS.matches(b.text.trim())) null else if (TextFiles.isNumberedHeading(b.text)) Part.Title(b.text) else Part.Paragraph(b.text)
      Block.Kind.COUPLET -> Part.Paragraph(b.parts.joinToString("، ") + ".")
      else -> null
    }

    fun models(dir: File, threads: Int): BookModels {
      val env = OrtEnvironment.getEnvironment()
      return BookModels(
        reader = KetabOcr(File(dir, "ocr_reader.onnx").readBytes(), File(dir, "ocr_lines.onnx").readBytes(), threads),
        couplets = CoupletModel(env, File(dir, "ocr_couplets.onnx").path, threads),
        english = EnglishReader(env, File(dir, "ocr_english.onnx").path, threads),
      )
    }
  }
}
