package app.ketabgooya.voice

import kotlin.math.min
import kotlin.math.sqrt

/** The voice waits about a second before each phrase and sometimes inside one; a reader does not. */
object Silence {
  private const val FRAME = 240  // samples: 10 ms
  private const val QUIET = 0.012  // speech is levelled to about 0.11
  private const val SPEECH = 0.005
  private const val NOTHING = 0.0015  // the end of a soft `t` is this quiet, and so is the hiss that the voice often makes 0.1 s after its last sound
  private const val SOFT = 6  // frames in which such a `t` follows
  private const val AROUND = 2  // frames kept around the speech
  private const val INSIDE = 20

  fun trim(x: FloatArray): FloatArray {
    val level = DoubleArray((x.size + FRAME - 1) / FRAME) { f ->
      var sum = 0.0
      val end = min(x.size, (f + 1) * FRAME)
      for (i in f * FRAME until end) sum += x[i] * x[i]
      sqrt(sum / (end - f * FRAME))
    }
    val first = level.indexOfFirst { it > SPEECH }
    if (first < 0) return x
    val loud = level.indexOfLast { it > SPEECH }
    val last = (loud..min(level.lastIndex, loud + SOFT)).last { it == loud || level[it] > NOTHING }
    val keep = ArrayList<Int>()
    var quiet = 0
    for (f in maxOf(0, first - AROUND)..min(level.lastIndex, last + AROUND)) {
      quiet = if (level[f] > QUIET) 0 else quiet + 1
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
