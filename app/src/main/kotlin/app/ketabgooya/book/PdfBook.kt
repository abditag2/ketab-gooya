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
class PdfBook(private val pdf: File, workDir: File) {
  private val job = BookJob(workDir)

  fun pageCount(): Int = open().use { it.pageCount }

  private fun open() = PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))

  /** Reads the pages not read before; [onPage] gets the number done and may return false to stop. */
  fun read(models: () -> BookModels, onPage: (Int, Int) -> Boolean): Boolean = open().use { renderer ->
    job.readPageSizes(pdf)
    val total = renderer.pageCount
    for (i in 0 until total) {
      if (!onPage(i, total)) return false
      if (!job.isDone(i)) job.analyze(models(), renderer, i, pdf.path)
    }
    onPage(total, total)
  }

  fun parts(): List<Part> {
    val pages = (0 until pageCount()).filter(job::isDone).map(job::load)
    BookRules.fixBook(pages)
    return BookRenderer().render(pages).flatten().mapNotNull(::part)
  }

  companion object {
    /** Notes, tables, pictures and code are for the eye: they are not read aloud. */
    fun part(b: Block): Part? = when (b.kind) {
      Block.Kind.HEADING -> Part.Title(b.text)
      Block.Kind.PARAGRAPH -> Part.Paragraph(b.text)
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
