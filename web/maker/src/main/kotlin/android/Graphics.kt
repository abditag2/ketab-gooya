// Stand-ins for the few Android classes that the app's page reader uses. Pictures are ARGB numbers in memory.
package android.graphics

import java.awt.image.BufferedImage
import java.io.OutputStream
import javax.imageio.ImageIO

class Bitmap private constructor(val width: Int, val height: Int, internal val pixels: IntArray) {
  enum class Config { ARGB_8888 }
  enum class CompressFormat { PNG }

  fun eraseColor(color: Int) = pixels.fill(color)

  fun getPixels(to: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
    for (r in 0 until h) pixels.copyInto(to, offset + r * stride, (y + r) * width + x, (y + r) * width + x + w)
  }

  fun compress(format: CompressFormat, quality: Int, to: OutputStream): Boolean {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, width, height, pixels, 0, width)
    return ImageIO.write(image, format.name.lowercase(), to)
  }

  fun recycle() {}

  companion object {
    fun createBitmap(width: Int, height: Int, config: Config) = Bitmap(width, height, IntArray(width * height))
    fun createBitmap(from: Bitmap, x: Int, y: Int, w: Int, h: Int) = Bitmap(w, h, IntArray(w * h).also { from.getPixels(it, 0, w, x, y, w, h) })
  }
}

object Color {
  const val WHITE = -1
}

/** Only ever a scaling that stretches the page over the whole picture. */
class Matrix {
  fun setScale(x: Float, y: Float) {}
}
