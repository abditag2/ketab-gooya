// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/convert.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin; pages are saved one by one so a conversion can stop and go on later.
// Modified for Ketab Gooya: writing DOCX, EPUB and searchable PDF files is left out.
// See NOTICE in the repository root.
package io.github.saeidh.ketab.core.book

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import io.github.saeidh.ketab.core.Preprocess
import org.json.JSONObject
import java.io.File

/**
 * One book conversion in a folder: `pages/<name>.json` for every analysed page and `assets/<file>.png` for its
 * pictures. A page already in `pages/` is not analysed again, so a stopped conversion goes on where it stopped.
 */
class BookJob(val dir: File, private val stem: String = "book") {
  private var boxes: List<DoubleArray>? = null

  /** The exact page sizes of [pdf] (see [PdfPages.pageBoxes]); read once. */
  fun readPageSizes(pdf: File) {
    boxes = runCatching { PdfPages.pageBoxes(pdf) }.getOrDefault(emptyList())
  }

  private fun render(renderer: PdfRenderer, index: Int) = renderer.openPage(index).use { page ->
    PdfPages.render(page, PdfPages.pageSize(page.width, page.height, boxes ?: emptyList()))
  }

  private val pagesDir = File(dir, "pages")
  private val assetsDir = File(dir, "assets")

  /** The page's name: `<stem>_p0003` for PDF page 3 (1-based). */
  fun name(index: Int) = "%s_p%04d".format(stem, index + 1)

  private fun file(index: Int) = File(pagesDir, "${name(index)}.json")

  fun isDone(index: Int) = file(index).exists()

  /** Renders PDF page [index] (0-based), analyses it and saves it with its pictures. */
  fun analyze(models: BookModels, renderer: PdfRenderer, index: Int, pdf: String): Page {
    val (bitmap, scale) = render(renderer, index)
    try {
      val gray = Preprocess.toGray(bitmap)
      val result = Analyze.analyzePage(models, name(index), gray, Source(pdf, index, scale, hasText = false, scan = true))
      gray.release()
      assetsDir.mkdirs()
      for ((file, b) in result.crops) {
        val crop = Bitmap.createBitmap(bitmap, b[0], b[1], b[2] - b[0], b[3] - b[1])
        File(assetsDir, file).outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        crop.recycle()
      }
      save(index, result.page)
      return result.page
    } finally {
      bitmap.recycle()
    }
  }

  private fun save(index: Int, page: Page) {
    pagesDir.mkdirs()
    val tmp = File(pagesDir, "${name(index)}.part")
    tmp.writeText(page.toJson().toString())
    tmp.renameTo(file(index))  // only a whole page counts as done
  }

  fun load(index: Int): Page = Page.fromJson(JSONObject(file(index).readText()))
}
