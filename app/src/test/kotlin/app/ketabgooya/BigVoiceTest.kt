package app.ketabgooya

import app.ketabgooya.voice.BytePieces
import app.ketabgooya.voice.Marks
import app.ketabgooya.voice.Reader
import org.junit.Assert.assertEquals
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
    assertEquals("«کِه", Marks.write("«که", listOf(11, 8)))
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
