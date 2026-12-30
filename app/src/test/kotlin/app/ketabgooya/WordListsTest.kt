package app.ketabgooya

import app.ketabgooya.voice.WordLists
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.File

class WordListsTest {
  private val lists = File.createTempFile("words", ".txt").run {
    deleteOnExit()
    // sorted by bytes: دیر is left to the reader, فرخ is rare, کرم has two forms
    writeText("دیر\t2\tiai\nفرخ\t0\tksi\nکرم\t0\tkki lii\n")
    WordLists(this)
  }

  private fun better(word: String, vararg signs: Int, odds: (Int, Int) -> Float = { _, _ -> 0f }) = lists.better(word, signs, odds)

  @Test fun rareWordsAreLookedUp() = assertArrayEquals(intArrayOf(10, 18, 8), better("فرخ", 8, 8, 8))

  @Test fun theReaderKeepsItsEzafe() = assertArrayEquals(intArrayOf(10, 18, 11), better("فرخ", 8, 8, 11))

  @Test fun endingsAreTheReaders() = assertArrayEquals(intArrayOf(10, 18, 8, 9), better("فرخها", 8, 8, 8, 9).copyOf(4))

  @Test fun theReaderChoosesAmongTheForms() =
    assertArrayEquals(intArrayOf(11, 8, 8), better("کرم", 9, 9, 8) { letter, sign -> if (letter == 0 && sign == 11) 0f else -1f })

  @Test fun unknownAndCommonWordsStay() {
    assertArrayEquals(intArrayOf(9, 9, 9), better("دیر", 9, 9, 9))
    assertArrayEquals(intArrayOf(9, 9, 9), better("قشغ", 9, 9, 9))
  }
}
