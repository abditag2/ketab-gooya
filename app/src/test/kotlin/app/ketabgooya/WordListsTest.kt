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
    writeText("#\t10000\t\nبود\t500\t\nدیر\t100\tiai\nفرخ\t0\tksi\nپنجره\t60\t\nکرم\t0\tkki lii\nکوچک\t40\t\nگفت\t900\t\tnii iii\nگوشی\t300\tigie\t-\n")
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

  @Test fun aWellKnownWordIsSaidAsTheLessonsHaveIt() {
    val odds = { letter: Int, sign: Int -> if (letter == 0 && sign == 13) 0f else -1f }
    assertArrayEquals(intArrayOf(13, 8, 8), better("گفت", 13, 12, 8, odds = odds))  // gofit
    assertArrayEquals(intArrayOf(13, 8, 11), better("گفت", 13, 12, 11, odds = odds))  // its ezafe stays
    assertArrayEquals(intArrayOf(8, 8, 8), better("گفت", 8, 8, 8, odds = odds))
    for (form in listOf(intArrayOf(8, 6, 8, 4), intArrayOf(8, 6, 12, 11), intArrayOf(8, 6, 12, 7), intArrayOf(8, 6, 8, 7))) assertArrayEquals(form, better("گوشی", *form, odds = odds))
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

  /** [signs]: one for each letter, as the reader gave them; what stands between the letters has none. */
  private fun settled(text: String, vararg signs: Int): List<Int> {
    val at = text.indices.filter { text[it].isLetter() }
    return IntArray(text.length).also { s -> at.forEachIndexed { k, i -> s[i] = signs[k] }; Certain.mend(text, s) }.let { s -> at.map { s[it] } }
  }

  @Test fun noEzafeStandsBeforeAVerb() {
    assertEquals(listOf(10, 8, 12, 0, 8) + listOf(8, 1), settled("تغییر را", 10, 8, 12, 0, 11, 8, 1))  // taqyir-e rA
    assertEquals(listOf(12, 9, 12, 8, 4, 13, 6, 8), settled("سیاسی بود", 12, 9, 12, 12, 11, 13, 6, 8).let { it.take(3) + it.drop(3) })  // siyAsiy-e bud
    assertEquals(listOf(11, 8, 1, 8, 12, 4, 10, 8, 8), settled("کتاب می\u200cکرد", 11, 8, 1, 11, 12, 4, 10, 8, 8))
    for ((t, s) in listOf("مرد میان" to intArrayOf(10, 8, 11, 12, 9, 0, 8), "مرد بزرگ" to intArrayOf(10, 8, 11, 13, 13, 8, 8), "مرد، را" to intArrayOf(10, 8, 11, 8, 1), "خانه\u200cی که" to intArrayOf(9, 0, 8, 3, 11, 8, 3)))
      assertEquals(t, s.toList(), settled(t, *s))
  }

  @Test fun theArticleLosesItsLBeforeLettersOfTheSun() {
    assertEquals(listOf(10, 8, 13, 0, 0, 18, 17, 0, 8), settled("عبدالرزاق", 10, 8, 13, 0, 8, 10, 17, 0, 8))
    assertEquals(listOf(5, 0, 18, 12, 0, 8), settled("الرشید", 5, 8, 10, 12, 0, 8))
    for ((t, s) in listOf("سالروز" to intArrayOf(8, 1, 8, 8, 6, 8), "التماس" to intArrayOf(11, 8, 11, 8, 1, 8), "عبدالکریم" to intArrayOf(10, 8, 13, 0, 8, 10, 12, 0, 8)))
      assertEquals(t, s.toList(), settled(t, *s))
  }
}
