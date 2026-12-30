package app.ketabgooya

import app.ketabgooya.book.Chapters
import app.ketabgooya.book.SpeechText
import app.ketabgooya.book.TextFiles
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Voice
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Not a test: says the sample book for scripts/make_sample_book.py, as Maker does on the phone. */
class SampleBook {
  @Test fun say() {
    val out = File(System.getenv("SAMPLE_BOOK_OUT").also { assumeTrue(it != null) }!!).apply { mkdirs() }
    val dir = File("src/main/assets/models")
    val titles = StringBuilder()
    Voice(dir, FrontEnd(Reader(dir, 4), { emptyMap() }) { EnglishPhonemizer(emptyMap()) }, 4).use { v ->
      Chapters.of(TextFiles.txt(File("src/main/assets/sample/source.txt").readBytes())).forEachIndexed { c, chapter ->
        val name = "%03d".format(c + 1)
        val spoken = StringBuilder()
        var samples = 0L
        File(out, "$name.pcm").outputStream().buffered().use { o ->
          fun write(x: FloatArray) {
            val b = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in x) b.putShort((s.coerceIn(-1f, 1f) * 32767).toInt().toShort())
            o.write(b.array())
            samples += x.size
          }
          fun silence(ms: Int) = write(FloatArray(Voice.SAMPLE_RATE * ms / 1000))
          silence(300)
          for (u in chapter.paragraphs.flatMap(SpeechText::utterances)) {
            spoken.append(samples * 1000 / Voice.SAMPLE_RATE).append('\t').append(u.text).append(if (u.pauseMs == SpeechText.PAUSE_PARAGRAPH) "\t¶\n" else "\n")
            write(v.speak(u.text, u.before, u.after))
            silence(u.pauseMs)
          }
        }
        File(out, "$name.txt").writeText(spoken.toString())
        titles.append(name).append('\t').append(chapter.title).append('\n')
      }
    }
    File(out, "titles.tsv").writeText(titles.toString())
  }
}
