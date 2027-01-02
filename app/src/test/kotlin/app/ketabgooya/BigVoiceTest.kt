package app.ketabgooya

import app.ketabgooya.voice.BigVoice
import app.ketabgooya.voice.BytePieces
import app.ketabgooya.voice.Marks
import app.ketabgooya.voice.Reader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** How the big voice is told what to say. What needs its files is skipped without them. */
class BigVoiceTest {
  private val dir = File("src/main/assets/models")

  @Test fun theMarksOfAWord() {
    assertEquals("کِنارِ", Marks.write("کنار", listOf(11, 8, 1, 11)))
    assertEquals("کِنار", Marks.write("کنار", listOf(11, 8, 1, 11), ezafe = false))
    assertEquals("خانه\u200cیِ", Marks.write("خانه", listOf(9, 0, 8, 7)))
    assertEquals("بَنّا", Marks.write("بنا", listOf(10, 16, 1)))
    assertEquals("حَتّا", Marks.write("حتی", listOf(10, 16, 1)))  // with its ya the voice says "hatti"
    assertEquals("«کِه", Marks.write("«که", listOf(11, 8)))
  }

  /** Written as the reader's signs stand, each of these was said wrongly in a quarter to all of the places of a whole book. */
  @Test fun theMarksLeaveNothingToGuess() {
    assertEquals("مَثَلاً،", Marks.write("مثلا،", listOf(10, 10, 8, 2)))
    assertEquals("مَثَلاً", Marks.write("مثلاً", listOf(10, 10, 8, 2)))
    assertEquals("بِلَخَرِه", Marks.write("بالاخره", listOf(8, 3, 8, 2, 10, 11, 0)))
    assertEquals("تَأکید", Marks.write("تاکید", listOf(10, 8, 8, 4, 8)))
    assertEquals("جُرأَت", Marks.write("جرات", listOf(13, 8, 10, 8)))
    assertEquals("تَعادُل", Marks.write("تعادل", listOf(8, 2, 9, 13, 8)))
    assertEquals("فوُقُ\u200cالعادِه", Marks.write("فوق\u200cالعاده", listOf(8, 5, 8, 5, 8, 8, 1, 11, 0)))
    assertEquals("دَست\u200cاَنداز", Marks.write("دست\u200cانداز", listOf(10, 8, 8, 10, 8, 8, 1, 8)))
    assertEquals("آشنایی", Marks.write("آشنایی", listOf(9, 8, 9, 0, 8, 4)))
    assertEquals("خُوک\u200cها", Marks.write("خوک\u200cها", listOf(8, 6, 8, 8, 1)))
    assertEquals("خوب", Marks.write("خوب", listOf(8, 6, 8)))
  }

  @Test fun anEnglishSentenceIsToldAsEnglish() {
    assertTrue("<|lang_start|>en<|lang_end|>" in BigVoice.head("It was a bright cold day in April, and the clocks were striking 13."))
    for (persian in listOf("کِتابِ The Great Gatsby را خواند.", "صَفحه‌یِ ۱۲", "…")) assertTrue(persian, "<|lang_start|>fa<|lang_end|>" in BigVoice.head(persian))
  }

  @Test fun aSentenceIsMarked() {
    assumeTrue(File(dir, "reader.onnx").exists())
    Reader(dir, 2).use { r ->
      assertEquals("گُلِ سُرخ را به مَن داد، وَ رَفت.", r.marked("گل سرخ را به من داد، و رفت."))
      assertEquals("شَبِ سَردِ زِمِستان بود.", r.marked("شب سرد زمستان بود."))
    }
  }

  /** The same pieces as the model's own tokenizer. SAME: a file of `text<TAB>numbers`, made with it. */
  @Test fun thePiecesAreTheModelsOwn() {
    val file = File(System.getenv("BIG_VOICE") ?: "$dir", "big_tokens.txt")
    assumeTrue(file.exists())
    val pieces = BytePieces(file)
    assertEquals(listOf(21360, 27910, 11798, 73771, 5703, 44330, 14391, 125646, 53710, 5703, 74315, 27910, 127106, 45593, 27910, 128793, 13), pieces.of("بَنّا دیوار را خَراب کَرد.").toList())
    File(file.parentFile, "same.tsv").takeIf { it.exists() }?.forEachLine { line ->
      val (text, ids) = line.split('\t')
      assertEquals(text, ids, pieces.of("<|text_start|>$text<|text_end|>").joinToString(" "))
    }
  }
}
