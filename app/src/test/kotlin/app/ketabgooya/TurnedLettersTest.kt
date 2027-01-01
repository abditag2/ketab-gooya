package app.ketabgooya

import app.ketabgooya.book.Part
import app.ketabgooya.book.TurnedLetters
import app.ketabgooya.voice.WordLists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

class TurnedLettersTest {
  private val words = File.createTempFile("words", ".txt").run {
    deleteOnExit()
    writeText(listOf("#\t10000\t", "حالا\t900\t", "بالا\t800\t", "لاغر\t20\t", "خلاق\t3\t", "علاف\t2\t", "نیکلای\t1\t", "لاله\t9\t", "سال\t700\t", "حاال\t1\t", "کالس\t0\tibji", "کلاس\t2000\t", "مالک\t50\t", "ملاک\t700\t").sorted().joinToString("\n", postfix = "\n"))
    WordLists(this)
  }

  @Test fun aBookFromAPdfIsPutRight() {
    val book = listOf(Part.Title("نیک\u200cالی"), Part.Paragraph("حاال باال را دید: «سال الغر خالق!» و عالف شد."))
    assertEquals(listOf(Part.Title("نیک\u200cلای"), Part.Paragraph("حالا بالا را دید: «سال لاغر خلاق!» و علاف شد.")), TurnedLetters.mend(book, words))
  }

  @Test fun aBookWithOneOddNameStays() {
    val book = listOf(Part.Paragraph("حالا الغر آمد."))
    assertSame(book, TurnedLetters.mend(book, words))
  }

  @Test fun aNameThatComesBackStays() {
    val book = listOf(Part.Paragraph("باال الغر خالق عالف الله"), Part.Paragraph("نیکالی ".repeat(8).trim()))
    assertEquals(listOf(Part.Paragraph("بالا لاغر خلاق علاف لاله"), book[1]), TurnedLetters.mend(book, words))
  }

  @Test fun aKnownWordIsTurnedIfThatIsFarMoreUsual() {
    val book = listOf(Part.Paragraph("باال الغر خالق عالف الله"), Part.Paragraph("حاال مالک کالس"))
    assertEquals("حالا مالک کلاس", TurnedLetters.mend(book, words)[1].text)
    assertEquals("حالا مالک کالس، کلاس", TurnedLetters.mend(book.take(1) + Part.Paragraph("حاال مالک کالس، کلاس"), words)[1].text)
  }
}
