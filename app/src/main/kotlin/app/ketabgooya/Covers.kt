package app.ketabgooya

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.ByteArrayOutputStream

/** Every book gets a plain cover: a colour of its own and its title. */
object Covers {
  private val colors = intArrayOf(0xFF8A3B2A.toInt(), 0xFF0F4C5C.toInt(), 0xFF4B5A2A.toInt(), 0xFF56456E.toInt(), 0xFF7A5418.toInt(), 0xFF2F5D50.toInt(), 0xFF7B3553.toInt(), 0xFF34507E.toInt())

  fun color(title: String) = colors[Math.floorMod(title.hashCode(), colors.size)]

  /** The picture on the lock screen; the title is written beside it there. */
  fun png(title: String): ByteArray {
    val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(color(title))
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 0, 0, 0) }
    c.drawRect(236f, 0f, 256f, 256f, p)
    p.apply { color = Color.WHITE; textSize = 130f; textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true }
    c.drawText(title.trim().take(1), 118f, 170f, p)
    return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
  }
}
