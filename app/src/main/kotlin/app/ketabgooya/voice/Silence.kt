package app.ketabgooya.voice

import kotlin.math.min
import kotlin.math.sqrt

/** The voice waits about a second before each phrase and sometimes inside one; a reader does not. */
object Silence {
  private const val FRAME = 240  // samples: 10 ms
  private const val QUIET = 0.012  // speech is levelled to about 0.11
  private const val BEFORE = 4  // frames of quiet kept around the speech, so that soft sounds are not cut
  private const val AFTER = 8
  private const val INSIDE = 20

  fun trim(x: FloatArray): FloatArray {
    val loud = BooleanArray((x.size + FRAME - 1) / FRAME) { f ->
      var sum = 0.0
      val end = min(x.size, (f + 1) * FRAME)
      for (i in f * FRAME until end) sum += x[i] * x[i]
      sqrt(sum / (end - f * FRAME)) > QUIET
    }
    val first = loud.indexOf(true)
    if (first < 0) return x
    val last = loud.lastIndexOf(true)
    val keep = ArrayList<Int>()
    var quiet = 0
    for (f in maxOf(0, first - BEFORE)..min(loud.lastIndex, last + AFTER)) {
      quiet = if (loud[f]) 0 else quiet + 1
      if (quiet <= INSIDE) keep += f
    }
    val out = FloatArray(keep.sumOf { min(x.size, (it + 1) * FRAME) - it * FRAME })
    var at = 0
    for (f in keep) {
      val end = min(x.size, (f + 1) * FRAME)
      x.copyInto(out, at, f * FRAME, end)
      at += end - f * FRAME
    }
    val fade = min(FRAME, out.size / 2)
    for (i in 0 until fade) {
      out[i] *= i / fade.toFloat()
      out[out.lastIndex - i] *= i / fade.toFloat()
    }
    return out
  }
}
