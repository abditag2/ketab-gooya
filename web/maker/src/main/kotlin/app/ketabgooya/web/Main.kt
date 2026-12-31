package app.ketabgooya.web

import ai.onnxruntime.OrtEnvironment
import android.content.Assets
import android.content.Context
import app.ketabgooya.book.Chapter
import app.ketabgooya.book.Draft
import app.ketabgooya.book.Epub
import app.ketabgooya.book.PdfBook
import app.ketabgooya.book.SpeechText
import app.ketabgooya.book.TextFiles
import app.ketabgooya.voice.Breaths
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.Narrator
import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Voice
import io.github.saeidh.ketab.core.KetabOcr
import io.github.saeidh.ketab.core.book.BookModels
import io.github.saeidh.ketab.core.book.CoupletModel
import io.github.saeidh.ketab.core.book.EnglishReader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.system.exitProcess

/**
 * Makes one book, as the app's Maker does: `maker KIND BOOK FOLDER ASSETS THREADS`, KIND being pdf, epub or txt.
 * Every chapter becomes FOLDER/audio/0000.wav, and 0000.json with its sentences: when each begins, its words, and how the voice was told to say them. One that is there already as .mp3 is not made again. What has been read is
 * kept in FOLDER/text. With READ=only it speaks nothing and writes FOLDER/text/0000-read.json, the chapter's sentences with the vowels that the reader gives
 * them; where such a file is, its sentences are spoken as they stand there, so somebody may go over them in between. Tells the server how far it is in
 * lines of JSON; nothing of the book goes anywhere else.
 */
fun main(args: Array<String>) {
  val (kind, book, folder, assets) = args
  val threads = args[4].toInt()
  try {
    make(kind, File(book), File(folder), File(assets), threads)
  } catch (e: Throwable) {
    if (System.getenv("MAKER_TRACE") != null) e.printStackTrace()  // for repairs, never on the server
    tell("error" to when (e) {
      is SecurityException -> "password"
      is NothingToRead -> "empty"
      is java.io.IOException, is IllegalArgumentException -> "broken"
      else -> "failed"
    }, "type" to e.javaClass.simpleName)  // not the message: it may hold words of the book
    exitProcess(1)
  }
  exitProcess(0)
}

private class NothingToRead : Exception()

private fun tell(vararg facts: Pair<String, Any>) {
  println(JSONObject(facts.toMap()).toString())
  if (System.out.checkError()) exitProcess(1)  // the server is gone; it makes the book on when it is back
}

private val READ_ONLY = System.getenv("READ") == "only"

/** The chapter as it is spoken: the number of the paragraph and the sentence, or a part of a long one. */
private fun lines(chapter: Chapter) = chapter.paragraphs.flatMapIndexed { p, text -> SpeechText.utterances(text).map { p to it } }

private const val READING = 0.2  // reading's share of the work, as in the app

private fun make(kind: String, source: File, folder: File, assets: File, threads: Int) {
  val models = File(assets, "models")
  val text = File(folder, "text").apply { mkdirs() }
  val audio = File(folder, "audio").apply { mkdirs() }
  val draft = Draft(File(text, "chapters.json"))
  val pdf = if (kind == "pdf") PdfBook(source, text) else null
  var reader: BookModels? = null
  val front by lazy {
    val breaths = File(models, "breaths.tsv").useLines { Breaths(it) }
    FrontEnd(Reader(models, threads), { emptyMap() }, breaths) { EnglishPhonemizer.loadFromAssets(Context(Assets(assets))) }
  }
  val voice by lazy { Narrator.open(models, front, threads) }
  var pages = 0  // of a PDF; 0: not known yet
  var page = 0  // read so far
  var read = if (draft.complete) 1.0 else 0.0  // share of the pages
  var known = read  // share of the book whose text is in the draft
  var spoken = 0.0  // letters
  fun progress() = tell("progress" to (READING * read + (1 - READING) * spoken * known / maxOf(1, draft.letters)).coerceIn(0.0, 0.99), "page" to page, "pages" to pages)

  if (draft.complete && !File(folder, "book.epub").exists()) giveText(kind, source, folder, draft)
  var next = 0
  while (true) {
    while (next < draft.spoken.size) {
      val chapter = draft.spoken[next]
      val name = "%04d".format(next)
      if (READ_ONLY) {
        val read = lines(chapter).map { (paragraph, u) -> JSONObject().put("paragraph", paragraph).put("text", u.text).put("marked", front.marked(u.text, u.before, u.after)) }
        File(text, "$name-read.json").writeText(JSONArray(read).toString())
      } else if (!File(audio, "$name.mp3").exists()) {
        val before = spoken
        val wav = File(audio, "$name.wav")
        val sentences = JSONArray()
        val seconds = Wav(File(audio, "$name.part")).use { out ->
          out.silence(300)
          val lines = lines(chapter)
          val given = File(text, "$name-read.json").takeIf { it.exists() }?.let { JSONArray(it.readText()) }?.takeIf { it.length() == lines.size }
          lines.forEachIndexed { i, (paragraph, u) ->
            val said = front.clauses(u.text, u.before, u.after).joinToString(" | ")
            sentences.put(JSONObject().put("at", Math.round(out.seconds * 100) / 100.0).put("paragraph", paragraph).put("text", u.text).put("said", said))
            out.write(given?.getJSONObject(i)?.takeIf { it.getString("text") == u.text }?.let { voice.read(it.getString("marked")) } ?: voice.speak(u.text, u.before, u.after))
            out.silence(u.pauseMs)
            spoken = before + chapter.letters * (i + 1.0) / lines.size
            progress()
          }
          out.seconds
        }
        File(audio, "$name.json").writeText(sentences.toString())
        check(File(audio, "$name.part").renameTo(wav))
        spoken = before
        tell("chapter" to next, "title" to chapter.title, "seconds" to seconds)
      }
      spoken += chapter.letters
      next++
    }
    if (draft.complete) break
    if (pdf == null) {
      draft.add(if (kind == "epub") TextFiles.epub(source) else TextFiles.txt(source.readBytes()), 0, true)
      read = 1.0
      known = 1.0
    } else {
      pdf.read(draft, { reader ?: readers(models, text, threads).also { reader = it } }) { done, total ->
        read = done.toDouble() / total
        page = done
        pages = total
        progress()
        true
      }
      known = if (draft.complete) 1.0 else read
    }
    if (draft.complete && draft.chapters.isEmpty()) throw NothingToRead()
    if (draft.complete) giveText(kind, source, folder, draft)
  }
  tell("done" to true, "chapters" to draft.spoken.size, "letters" to draft.letters)
}

/** FOLDER/book.epub, for reading apps. Its title is in TITLE. */
private fun giveText(kind: String, source: File, folder: File, draft: Draft) {
  val part = File(folder, "book.epub.part")
  if (kind == "epub") source.copyTo(part, overwrite = true)
  else part.outputStream().use { Epub.write(it, UUID.randomUUID().toString(), System.getenv("TITLE") ?: "کتاب", draft.chapters, null) }
  check(part.renameTo(File(folder, "book.epub")))
  tell("text" to true, "foreign" to (draft.spoken.size < draft.chapters.size))
}

/**
 * PdfBook.models for a computer: there, Java gets the English reader's list of letters cut off at its first letter of four
 * bytes. It has two, 𝑢 and 𝜓 of formulas; in a copy of the model they become u and ψ.
 */
private fun readers(models: File, work: File, threads: Int): BookModels {
  val english = File(work, "ocr_english.onnx")
  val bytes = File(models, "ocr_english.onnx").readBytes()
  val list = String(bytes, Charsets.ISO_8859_1).indexOf("characters")  // one letter for each byte
  for ((from, to) in listOf("𝑢" to "u   ", "𝜓" to "ψ  ")) {
    val (a, b) = from.toByteArray() to to.toByteArray()
    val at = (list until bytes.size - a.size).firstOrNull { i -> a.indices.all { bytes[i + it] == a[it] } }
    if (at != null) b.copyInto(bytes, at)
  }
  english.writeBytes(bytes)
  val env = OrtEnvironment.getEnvironment()
  return BookModels(
    reader = KetabOcr(File(models, "ocr_reader.onnx").readBytes(), File(models, "ocr_lines.onnx").readBytes(), threads),
    couplets = CoupletModel(env, File(models, "ocr_couplets.onnx").path, threads),
    english = EnglishReader(env, english.path, threads),
  )
}

/** 24 kHz, mono, 16 bits. */
private class Wav(file: File) : AutoCloseable {
  private val f = RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(44)) }
  private var samples = 0
  val seconds get() = samples.toDouble() / Voice.SAMPLE_RATE

  fun write(x: FloatArray) {
    val b = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (v in x) b.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
    f.write(b.array())
    samples += x.size
  }

  fun silence(ms: Int) = write(FloatArray(Voice.SAMPLE_RATE * ms / 1000))

  override fun close() {
    val rate = Voice.SAMPLE_RATE
    val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    h.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
    h.putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
    f.seek(0)
    f.write(h.array())
    f.close()
  }
}
