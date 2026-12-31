package app.ketabgooya.voice

/** How high a voice is, in Hz, every 20 ms where there is one. */
object Pitch {
  private const val WINDOW = 1200  // samples: 50 ms
  private const val STEP = 480
  private const val LOUD = 0.02

  fun of(x: FloatArray): List<Double> = (0 until x.size - WINDOW step STEP).mapNotNull { from ->
    val w = DoubleArray(WINDOW) { x[from + it].toDouble() }.let { w -> w.average().let { m -> DoubleArray(WINDOW) { w[it] - m } } }
    val whole = w.sumOf { it * it }
    if (whole < WINDOW * LOUD * LOUD) return@mapNotNull null
    val alike = (68..400).map { lag -> var s = 0.0; for (i in lag until WINDOW) s += w[i] * w[i - lag]; s }
    val best = alike.indices.maxBy { alike[it] }
    if (alike[best] > whole / 2) Voice.SAMPLE_RATE.toDouble() / (68 + best) else null
  }
}
