package app.ketabgooya.voice

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** The voice waits about a second before each phrase and sometimes inside one; a reader does not. */
object Silence {
  private const val FRAME = 240  // samples: 10 ms
  private const val QUIET = 0.012  // speech is levelled to about 0.11
  private const val NOTHING = 0.0015  // the end of a soft `t` is this quiet; the silence of the light voice is about 0.0001
  private const val BEFORE = 3  // frames kept around the speech
  private const val AFTER = 5
  private const val SOFT_START = 12  // no sound begins or ends more softly for longer than this; the room of the large voice is as loud as a soft `t`, 0.3 s of it
  private const val SOFT_END = 18
  private const val INSIDE = 20

  /** [inside]: the longest silence that is left between two sounds, in frames. */
  fun trim(x: FloatArray, inside: Int = INSIDE): FloatArray {
    val level = DoubleArray((x.size + FRAME - 1) / FRAME) { f ->
      var sum = 0.0
      val end = min(x.size, (f + 1) * FRAME)
      for (i in f * FRAME until end) sum += x[i] * x[i]
      sqrt(sum / (end - f * FRAME))
    }
    val heard = level.indexOfFirst { it > NOTHING }
    if (heard < 0) return x
    val first = maxOf(heard, level.indexOfFirst { it > QUIET } - SOFT_START)
    val last = level.indexOfLast { it > NOTHING }.let { l -> level.indexOfLast { it > QUIET }.let { if (it < 0) l else min(l, it + SOFT_END) } }
    val keep = ArrayList<Int>()
    val quiet = ArrayList<Int>()
    fun rest() {  // a long silence is cut in its middle: the next sound may begin softly
      val start = min(SOFT_START, inside / 2)
      keep += if (quiet.size <= inside) quiet else quiet.take(inside - start) + quiet.takeLast(start)
      quiet.clear()
    }
    for (f in maxOf(0, first - BEFORE)..min(level.lastIndex, last + AFTER)) {
      if (level[f] <= QUIET) quiet += f else {
        rest()
        keep += f
      }
    }
    rest()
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

  /** Takes away what is lower than any voice: with time left after a short text, a model may fill it with a rumble (a Butterworth filter of the 4th order, 75 Hz). */
  fun rumble(x: FloatArray): FloatArray {
    val out = x.copyOf()
    val k = tan(PI * 75 / Voice.SAMPLE_RATE)
    for (q in doubleArrayOf(0.5412, 1.3066)) {
      val n = 1 / (1 + k / q + k * k)
      val a1 = 2 * (k * k - 1) * n
      val a2 = (1 - k / q + k * k) * n
      var z1 = 0.0
      var z2 = 0.0
      for (i in out.indices) {
        val v = out[i].toDouble()
        val y = n * v + z1
        z1 = -2 * n * v - a1 * y + z2
        z2 = n * v - a2 * y
        out[i] = y.toFloat()
      }
    }
    return out
  }
}
