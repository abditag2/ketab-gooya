package app.ketabgooya

import app.ketabgooya.voice.StandardText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StandardTextTest {
  /** The same table tests the Python side, where the voice and its vowel reader are trained. */
  @Test fun everyTextOfTheTable() {
    val wrong = javaClass.getResource("/standard.tsv")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { line ->
      val (a, b) = line.split('\t')
      val text = Regex("\\\\u([0-9a-f]{4})").replace(a) { it.groupValues[1].toInt(16).toChar().toString() }
      val got = StandardText.of(text).replace('\u200c', '~')
      if (got == b) null else "$a: wanted $b, got $got"
    }
    assertEquals(emptyList<String>(), wrong)
  }

  @Test fun nonsenseOfEveryKindKeepsThePromise() {
    val rng = Random(1)
    val likely = StandardText.ALPHABET.toList() + "01239۰۱۲٠١/%٪:,;?\"'*_|[]{}+=–—“”ـيكةۀ\u0654\u200d\u00ac\u00ad½°\$AaBeshT".toList() + List(12) { ' ' } + "سلامبرتوی".repeat(3).toList()
    repeat(30000) {
      val text = buildString {
        repeat(rng.nextInt(1, 24)) {
          if (rng.nextFloat() < 0.97f) append(likely.random(rng)) else appendCodePoint(if (rng.nextBoolean()) rng.nextInt(0x20, 0xD800) else rng.nextInt(0xE000, 0x1FFFF))
        }
      }
      val got = StandardText.of(text)
      assertTrue("$text gave $got", got.all { it in StandardText.ALPHABET })
      assertEquals(text, got, StandardText.of(got))
    }
  }
}
