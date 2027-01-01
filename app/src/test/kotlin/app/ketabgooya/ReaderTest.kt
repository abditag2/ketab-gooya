package app.ketabgooya

import app.ketabgooya.book.OneSound
import app.ketabgooya.book.RareWords
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Readings
import app.ketabgooya.voice.Saying
import app.ketabgooya.voice.WordPieces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The vowel reader. Skipped without its model. The same signs as in Python: `reader_export.py` in ketab-voice. */
class ReaderTest {
  private val dir = File("src/main/assets/models")

  private fun said(vararg texts: String): List<String> {
    assumeTrue(File(dir, "reader.onnx").exists())
    return Reader(dir, 2).use { r -> texts.map { t -> r.clauses(t).joinToString(" | ") { c -> c.joinToString(" ") { it.said } } } }
  }

  @Test fun signsBecomeSounds() {
    assertEquals("xAne-ye", Reader.said("خانه".toList(), listOf(9, 0, 8, 7)))
    assertEquals("kenAr-e", Reader.said("کنار".toList(), listOf(11, 8, 1, 11)))
    assertEquals("pA-ye", Reader.said("پای".toList(), listOf(8, 1, 11)))
    assertEquals("xAne-ye", Reader.said("خانهی".toList(), listOf(9, 0, 11, 0, 11)))
    assertEquals("bannA", Reader.said("بنا".toList(), listOf(10, 16, 1)))
    assertEquals("hatman", Reader.said("حتما".toList(), listOf(10, 8, 8, 2)))
    assertEquals("?o", Reader.said("و".toList(), listOf(13)))
  }

  /** The pieces of FaBERT, as its own program cuts them. */
  @Test fun theLongestPieceComesFirst() {
    val pieces = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]", "نمیڸخوام", "نمی", "کتابڸهای", "کتاب", "##ش", "را", "؛", "«", "»", "…", "سالی", "##زب", "##ری")
    val file = File.createTempFile("pieces", ".txt").apply { writeText(pieces.joinToString("\n")); deleteOnExit() }
    val text = "«نمی‌خوام کتاب‌هایش» را؛ سالیزبری ژ…"
    val (ids, piece) = WordPieces(file).of(text)
    assertEquals(listOf("[CLS]", "«", "نمیڸخوام", "کتابڸهای", "##ش", "»", "را", "؛", "سالی", "##زب", "##ری", "[UNK]", "…", "[SEP]"), ids.map { pieces[it.toInt()] })
    assertEquals("کتاب‌های", text.filterIndexed { i, _ -> piece[i] == 3L })
    assertEquals(" ".repeat(4), text.filterIndexed { i, _ -> piece[i] == 0L })
  }

  @Test fun theSentenceTellsHowToRead() {
    assertEquals(listOf("pedarbozorgaS sAl-e piS mord", "?An mard kolAh dASt"), said("پدربزرگش سال پیش مرد.", "آن مرد کلاه داشت."))
    assertEquals(listOf("gol-e sorx rA be man dAd | va raft", "kafShAyaS por ?az gel bud"), said("گل سرخ را به من داد، و رفت.", "کفش‌هایش پر از گل بود."))
    assertEquals(listOf("bannA divAr rA xarAb kard"), said("بنا دیوار را خراب کرد."))
    assertEquals(listOf("ketAb-e buf-e kur | rA xAndam", "goft | biyA"), said("کتاب «بوف کور» را خواندم.", "گفت: «بیا.»"))  // an ezafe reaches over the quotation mark
  }

  /** An answer to "how is this said?" is what the voice gets, in every sentence and with the ezafe of that sentence. */
  @Test fun anAnswerReachesTheVoice() {
    assumeTrue(File(dir, "reader.onnx").exists())
    var answers = emptyMap<String, Saying>()
    FrontEnd(Reader(dir, 2), { answers }) { EnglishPhonemizer(emptyMap()) }.use { f ->
      fun said(text: String) = f.clauses(text).joinToString(" ")
      val texts = listOf("کولبه رفت.", "کولبه‌ی چوبی", "برادر کولبه خندید.", "کولبه‌ها آمدند.")
      texts.map(::said)
      val signs = Readings.written("کولبه", "کَوْلُبه")!!
      answers = mapOf("کولبه" to signs)
      for (t in texts) assertTrue("$t: ${said(t)}", "kavlob" in said(t))
      answers = mapOf("کولبه" to Readings.written("کولبه", "خانِه")!!)  // written as it is heard, in other letters
      for (t in texts) assertTrue("$t: ${said(t)}", "xAne" in said(t))
      assertTrue(said("کولبه‌ی چوبی"), "xAneye" in said("کولبه‌ی چوبی").replace("-", ""))
    }
  }

  /** A name that the reader does not know sounds the same in the whole book, also after the work was stopped; what a person says about it goes before. */
  @Test fun oneNameHasOneSound() {
    assumeTrue(File(dir, "reader.onnx").exists())
    val known = File("src/main/assets/known_words.txt").readLines().toHashSet()
    val file = File.createTempFile("names", ".tsv").apply { delete(); deleteOnExit() }
    val book = listOf(
      "سنوبال نقشه‌ها را کشید.", "ناپلئون و سنوبال در هیچ کاری توافق نداشتند.", "حیوانات دور سنوبال جمع شدند.", "آن شب سنوبال از مزرعه گریخت.", "«کار سنوبال است!»",
      "از آن پس هر چه خراب می‌شد به گردن سنوبال می‌افتاد.", "سنوبال، رفیق قدیمی، دیگر برنگشت.",
    )
    fun sounds(names: OneSound?, answers: Map<String, Saying> = emptyMap()) = FrontEnd(Reader(dir, 2), { answers }, null, names) { EnglishPhonemizer(emptyMap()) }.use { f ->
      if (names != null) f.meet(book)
      val name = Regex("s[^ ]*b[Aa]l")
      book.map { t -> f.clauses(t).joinToString(" ").let { name.find(it)?.value ?: it } }
    }
    println("alone: ${sounds(null)}")
    val together = sounds(OneSound(file) { known })
    println("together: $together")
    assertEquals(together.toString(), 1, together.distinct().size)
    assertEquals(together, sounds(OneSound(file) { emptySet() }))  // from the file
    assertEquals(listOf("sanobal"), sounds(OneSound(file) { known }, mapOf("سنوبال" to Readings.written("سنوبال", "سَنُوبَل")!!)).distinct().map { it.replace("?", "") })
  }

  @Test fun rareWordsAreReadAtTheirPlaces() {
    assumeTrue(File(dir, "reader.onnx").exists())
    val known = File("src/main/assets/known_words.txt").readLines().toHashSet()
    val found = RareWords.find(listOf("ژوزه کنار پنجره نشسته بود.", "آن روز ژوزه به بازار رفت و نان خرید."), known, 9).single()
    Reader(dir, 1).use { r ->
      val w = RareWord.of(found, r)!!
      println("${w.word}: ${w.readings.joinToString { Readings.shown(w.word, it.signs) + " %.2f".format(it.share) }}")
      assertEquals(1.0, w.readings.sumOf { it.share }, 0.15)
    }
  }
}
