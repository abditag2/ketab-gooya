package app.ketabgooya

import io.github.saeidh.ketab.core.Ctc
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.ln

class PageTextTest {
  private val alphabet = listOf(" ", "ا", "ب", "–", "-")

  /** What the decoder writes when the network gives these chances for nothing, the letters above, and the rest. */
  private fun read(vararg columns: Map<Char, Double>): String {
    val rows = columns.flatMap { c -> (listOf('_') + alphabet.map { it[0] }).map { ln(c[it] ?: 1e-6).toFloat() } }.toFloatArray()
    return Ctc.decode(rows, 0, columns.size, alphabet.size + 1, alphabet).first
  }

  @Test fun aFaintDashBetweenWordsIsWritten() {
    val a = mapOf('ا' to 0.9)
    val b = mapOf('ب' to 0.9)
    val none = mapOf('_' to 0.9)
    val faint = mapOf('_' to 0.7, '–' to 0.2, '-' to 0.05)
    val gap = mapOf(' ' to 0.9)
    assertEquals("ا – ب", read(a, gap, faint, faint, none, gap, b))
    assertEquals("ا – ب", read(a, gap, faint, mapOf('–' to 0.8), faint, gap, b))
    assertEquals("a speck before the first letter of the line", "ا ب", read(a, gap, b, none, faint))
    assertEquals("nothing is there", "ا ب", read(a, gap, mapOf('_' to 0.9, '–' to 0.1), b))
  }
}
