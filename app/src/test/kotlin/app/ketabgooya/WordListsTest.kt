package app.ketabgooya

import app.ketabgooya.voice.Certain
import app.ketabgooya.voice.WordLists
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class WordListsTest {
  private val lists = File.createTempFile("words", ".txt").run {
    deleteOnExit()
    // sorted by bytes: دیر is left to the reader, فرخ is rare, کرم has two forms
    writeText("#\t10000\t\nبود\t500\t\nدیر\t100\tiai\nفرخ\t0\tksi\nپنجره\t60\t\nکرم\t0\tkki lii\nکوچک\t40\t\n")
    WordLists(this)
  }

  private fun better(word: String, vararg signs: Int, odds: (Int, Int) -> Float = { _, _ -> 0f }) = lists.better(word, signs, odds)

  @Test fun rareWordsAreLookedUp() = assertArrayEquals(intArrayOf(10, 18, 8), better("فرخ", 8, 8, 8))

  @Test fun theReaderKeepsItsEzafe() = assertArrayEquals(intArrayOf(10, 18, 11), better("فرخ", 8, 8, 11))

  @Test fun endingsAreTheReaders() = assertArrayEquals(intArrayOf(10, 18, 8, 9), better("فرخها", 8, 8, 8, 9).copyOf(4))

  @Test fun theReaderChoosesAmongTheForms() =
    assertArrayEquals(intArrayOf(11, 8, 8), better("کرم", 9, 9, 8) { letter, sign -> if (letter == 0 && sign == 11) 0f else -1f })

  @Test fun joinedWordsArePartedWhereTheirPartsAreKnown() {
    assertEquals("«پنجره\u200cدیر» بود", lists.apart("«پنجرهدیر» بود"))
    assertEquals("پنجره\u200cدیر", lists.apart("پنجره\u200cدیر"))
    assertEquals("قشغپنجره", lists.apart("قشغپنجره"))
  }

  @Test fun aSpaceLostBeforeKafIsOneBetweenTwoWords() = assertEquals("بود کوچک", lists.apart("بودکوچک"))

  @Test fun numbersInOnePieceAreParted() {
    assertEquals("بوسه‌ی سی و نهم:", lists.apart("بوسه‌ی سیونهم:"))
    assertEquals("صد و هشتاد و یکم", lists.apart("صدوهشتادویکم"))
    assertEquals("قیچیوسه", lists.apart("قیچیوسه"))
  }

  @Test fun unknownAndCommonWordsStay() {
    assertArrayEquals(intArrayOf(9, 9, 9), better("دیر", 9, 9, 9))
    assertArrayEquals(intArrayOf(9, 9, 9), better("قشغ", 9, 9, 9))
  }

  @Test fun whatIsCertainIsNotGuessed() {
    fun mended(text: String) = IntArray(text.length) { 9 }.also { Certain.mend(text, it) }
    fun at(text: String, part: String) = mended(text).copyOfRange(text.indexOf(part), text.indexOf(part) + part.length)
    assertArrayEquals(intArrayOf(13, 8), at("سی\u200cونه\u200cساله\u200cای", "نه"))
    assertArrayEquals(intArrayOf(13, 8), at("چهل و نه سال", "نه"))
    assertArrayEquals(intArrayOf(13, 13, 9), at("بیست و نهم", "نهم"))
    for (t in listOf("او و نه من", "کسی و نه چیزی", "سی و نهصد", "تله\u200cها", "تله\u200cای", "تله\u200cموش", "قتله\u200cگاه")) assertArrayEquals(t, IntArray(t.length) { 9 }, mended(t))
    assertArrayEquals(intArrayOf(11, 9, 9), at("تله\u200cفیلم", "تله"))
  }
}
