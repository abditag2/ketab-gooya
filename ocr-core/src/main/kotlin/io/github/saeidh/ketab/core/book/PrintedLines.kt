package io.github.saeidh.ketab.core.book

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

/**
 * Free-standing printed lines in the lower 85% of a page, such as the one above the footnotes: of any length, and
 * also faint or a little tilted, as in old scans. (Footnotes.separatorRules only knows short, level, black ones.)
 */
object PrintedLines {
  private const val WIDTH = 620

  /** x0, x1 and y of each line, as shares of the page, from top to bottom. */
  fun find(gray: Mat): List<DoubleArray> {
    val h = (WIDTH * gray.rows().toDouble() / gray.cols()).roundToInt()
    val g = Mat().also { Imgproc.resize(gray, it, Size(WIDTH.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA) }
    val paper = Mat().also { Imgproc.blur(g, it, Size(41.0, 41.0)) }
    val ink = Mat()
    Core.subtract(paper, g, ink)
    Imgproc.threshold(ink, ink, 22.0, 1.0, Imgproc.THRESH_BINARY)
    val run = Mat()
    Imgproc.dilate(ink, run, ones(1, 3))
    Imgproc.morphologyEx(run, run, Imgproc.MORPH_OPEN, ones(31, 1))
    Imgproc.morphologyEx(run, run, Imgproc.MORPH_CLOSE, ones(9, 3))
    val labels = Mat()
    val stats = Mat()
    val centers = Mat()
    val n = Imgproc.connectedComponentsWithStats(run, labels, stats, centers, 8)
    fun share(y0: Int, y1: Int, x: Int, w: Int): Double {
      val a = maxOf(0, y0)
      val b = minOf(h, y1)
      if (b <= a) return 1.0
      val part = ink.submat(Rect(x, a, w, b - a))
      return Core.mean(part).`val`[0].also { part.release() }
    }
    val out = (1 until n).mapNotNull { k ->
      val (x, y, w, t) = IntArray(5).also { stats.get(k, 0, it) }
      if (w < 50 || t > 4 + 0.03 * w || y < 0.15 * h || y + t > 0.96 * h) null
      else if (share(y - 5, y - 1, x, w) >= 0.12 || share(y + t + 1, y + t + 5, x, w) >= 0.12) null
      else doubleArrayOf(x.toDouble() / WIDTH, (x + w).toDouble() / WIDTH, (y + t / 2.0) / h)
    }
    listOf(g, paper, ink, run, labels, stats, centers).forEach(Mat::release)
    return out.sortedBy { it[2] }
  }

  private fun ones(w: Int, h: Int) = Mat(h, w, CvType.CV_8U, Scalar(1.0))
}
