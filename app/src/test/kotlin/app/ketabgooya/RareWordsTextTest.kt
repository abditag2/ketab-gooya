package app.ketabgooya

import app.ketabgooya.book.RareWords
import app.ketabgooya.voice.Reading
import app.ketabgooya.voice.Readings
import app.ketabgooya.voice.Saying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Which words are asked about, how their readings are written, and what is kept of the answers. No models needed. */
class RareWordsTextTest {
  private val known = File("src/main/assets/known_words.txt").readLines().toHashSet()
  private val book = listOf(
    "ژوزه کنار پنجره نشسته بود و مرد همسایه گل را در باغچه می‌کاشت.",
    "آن روز ژوزه به بازار رفت. مردش گفت که کرم خاک را نرم می‌کند.",
    "گل‌ها باز شدند و ژوزه‌ها خندیدند. شماره‌ی خانه ۱۲۳۴۵۶۷ بود.",
    "برتولدا یک بار آمد. مرد گفت گل کرم گل مرد کرم.",
  )

  @Test fun onlyWordsTheReaderDoesNotKnow() {
    val found = RareWords.find(book, known, 40)
    assertEquals(listOf("ژوزه"), found.map { it.word })  // not مرد، گل، کرم, which have two readings that both are right; not what comes once
    assertEquals(3, found[0].times)
    assertEquals(3, found[0].places.size)
    assertTrue(RareWords.sentence(found[0]).contains("ژوزه"))
  }

  @Test fun theEndOfAnArabicCompoundIsNoName() {
    val p = "کتاب را خواند و کتاب را رئیس‌الوزرا خواند و کتاب را ژوزه‌ها خواند"
    assertEquals(listOf("ژوزه"), RareWords.find(listOf(p, p), known, 40).map { it.word })
  }

  @Test fun aLongSentenceIsCutAroundTheWord() {
    val long = List(60) { "کتاب را خواند و" }.joinToString(" ")
    val s = RareWords.sentence(RareWords.find(listOf("$long ژوزه $long", "$long ژوزه $long"), known, 40)[0])
    assertTrue(s, s.length <= 202 && "ژوزه" in s && s.endsWith("…"))
    assertEquals("ژوزه", s.substring(RareWords.place(s, "ژوزه")!!))
  }

  @Test fun versesAndBadPagesAreNotAsked() {
    val noise = "قرقش زلغب ژوزه طمکس فغقثص بلقح"
    assertTrue(RareWords.find(listOf(noise, noise), known, 40).isEmpty())
  }

  @Test fun writtenByPeople() {
    val offered = listOf(Reading(listOf(13, 0, 10, 3), 0.6), Reading(listOf(13, 0, 13, 3), 0.4))  // ZozE?
    val word = "ژوزه"
    assertNull(Readings.written(word, word))
    assertNull(Readings.written(word, " ۱۲ "))
    assertEquals(word, Readings.written(word, "ژُوزِه", offered)!!.text)
    val heard = Readings.written("خواهر", "خاهَر")!!
    assertEquals("خاهر", heard.text)
    assertEquals(10, heard.signs?.get(2))  // hَ
    assertEquals(Readings.OPEN, heard.signs?.get(0))
  }

  @Test fun theEzafeBelongsToTheSentence() {
    val known = listOf(8, 10, 8)
    val odds = { k: Int, s: Int -> if (k == 2 && s == 11) 5f else if (k == 1 && s == 12) 9f else 0f }
    assertEquals(listOf(8, 10, 11), Readings.settle(known, false, odds))  // the vowel in the middle stays as it was answered
    assertEquals(known, Readings.settle(known, false) { _, _ -> 0f })
  }

  @Test fun aNameInYeIsTheSameWithAndWithoutItsEzafe() {
    fun odds(vararg signs: Int) = signs.map { s -> DoubleArray(24) { if (it == s) 1.0 else 0.0 } }
    fun said(vararg signs: Int) = Readings.bare("مری", odds(*signs), false).map { p -> p.indices.maxBy { p[it] } }
    assertEquals(listOf(11, 8, 4), said(11, 8, 4))  // meri
    assertEquals(listOf(11, 8, 4), said(11, 12, 11))  // meri-ye
    assertEquals(listOf(11, 11, 8), said(11, 11, 11))  // merey-e
  }

  @Test fun aQuestionOnlyWhereListAndReaderDisagree() {
    val likely = listOf(Reading(listOf(14, 8, 3), 0.9), Reading(listOf(11, 8, 3), 0.1))
    assertEquals(listOf(Reading(listOf(14, 8, 3), 1.0)), Readings.checked("سله", likely, listOf(listOf(14, 8, 3))))
    val all = Readings.checked("سله", likely, listOf(listOf(10, 8, 3)))
    assertEquals(listOf(listOf(10, 8, 3), listOf(14, 8, 3), listOf(11, 8, 3)), all.map { it.signs })
    assertEquals(1.0, all.sumOf { it.share }, 1e-9)
    assertEquals(likely, Readings.checked("سله", likely, emptyList()))
  }

  @Test fun whatIsKept() {
    fun word(w: String, times: Int, share: Double) = RareWord(w, times, "یک $w دو", listOf(Reading(listOf(8), share), Reading(listOf(10), 1 - share)))
    var b = BookWords(900, false, listOf(word("الف", 3, 0.5), word("بید", 9, 0.6), word("جیم", 30, 0.99)))
    assertEquals(listOf("بید", "الف"), b.questions.map { it.word })  // the most gained first; sure ones not at all
    b = b.copy(words = b.words.map { if (it.word == "بید") it.copy(answer = Saying("بید", listOf(10))) else it.copy(skipped = true) })
    assertTrue(b.questions.isEmpty())
    assertEquals(1, b.words[1].choice)
    assertEquals(mapOf("بید" to Saying("بید", listOf(10))), b.sayings())
    assertEquals(b, BookWords.of(b.json()))
    assertTrue(b.copy(hidden = true, words = listOf(word("الف", 3, 0.5))).questions.isEmpty())
    assertFalse(BookWords.of(b.json()).words[0].taken)
  }
}
