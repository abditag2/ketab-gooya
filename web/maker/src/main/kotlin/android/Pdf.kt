package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.ParcelFileDescriptor
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Android's PdfRenderer is pdfium. Here pdfium runs in a small Python program beside this one (server/pages.py). */
class PdfRenderer(file: ParcelFileDescriptor) : AutoCloseable {
  private val process = ProcessBuilder(System.getenv("PYTHON") ?: "python3", System.getenv("PAGES"), file.path).redirectError(ProcessBuilder.Redirect.DISCARD).start()
  private val input = DataInputStream(process.inputStream.buffered(1 shl 20))
  val pageCount: Int

  init {
    val n = runCatching { input.readInt() }.getOrDefault(-1)
    if (n == -2) throw SecurityException("the PDF has a password")
    if (n < 0) throw java.io.IOException("not a readable PDF")
    pageCount = n
  }

  private fun ask(vararg numbers: Int) = process.outputStream.run {
    write((numbers.joinToString(" ") + "\n").toByteArray())
    flush()
  }

  fun openPage(index: Int) = Page(this, index)

  override fun close() {
    process.destroy()
    process.waitFor()
  }

  class Page internal constructor(private val of: PdfRenderer, private val index: Int) : AutoCloseable {
    val width: Int
    val height: Int

    init {
      of.ask(index)
      width = of.input.readInt()
      height = of.input.readInt()
    }

    fun render(to: Bitmap, clip: Any?, matrix: Matrix, mode: Int) {
      of.ask(index, to.width, to.height)
      val bytes = ByteArray(to.width * to.height * 4).also(of.input::readFully)
      ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(to.pixels)
    }

    override fun close() {}

    companion object {
      const val RENDER_MODE_FOR_DISPLAY = 1
    }
  }
}
