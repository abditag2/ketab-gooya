package app.ketabgooya

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.ketabgooya.book.Chapter
import app.ketabgooya.book.Chapters
import app.ketabgooya.book.PdfBook
import app.ketabgooya.book.SpeechText
import app.ketabgooya.book.TextFiles
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.Voice
import app.ketabgooya.voice.VoiceId
import io.github.saeidh.ketab.core.book.BookModels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The bundled models as files, which is how ONNX Runtime loads them without filling the Java heap. */
object Models {
  private const val VERSION = "1"

  @Synchronized
  fun dir(context: Context): File {
    val dir = File(context.noBackupFilesDir, "models-$VERSION").apply { mkdirs() }
    for (name in context.assets.list("models").orEmpty()) {
      val file = File(dir, name)
      if (file.exists()) continue
      val part = File(dir, "$name.part")
      context.assets.open("models/$name").use { i -> part.outputStream().use { i.copyTo(it) } }
      check(part.renameTo(file))
    }
    return dir
  }

  fun has(context: Context, id: VoiceId) = !id.natural || "pocket_flow.onnx" in context.assets.list("models").orEmpty()

  /** Phones slow down when every core is busy; the fast cores are usually at most four. */
  val threads get() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

  fun voice(context: Context, id: VoiceId): Voice =
    Voice.open(id, dir(context), EnglishPhonemizer.loadFromAssets(context), context.library.corrections.value, threads)
}

/** Makes the audio of the waiting books, one after another. Every finished page and chapter is kept if it is stopped. */
class Maker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  private val library = context.library

  override suspend fun getForegroundInfo() = foreground("در حال آماده‌سازی", 0, 0)

  override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
    while (true) {
      val book = library.books.value.lastOrNull { it.working } ?: break
      try {
        make(book)
      } catch (e: CancellationException) {
        throw e  // stopped by the system: WorkManager starts it again and it goes on from there
      } catch (e: Throwable) {
        Log.e("KetabGooya", "could not make ${book.id}", e)
        library.update(book.id) { it.copy(stage = Stage.FAILED, error = message(e)) }
      }
    }
    Result.success()
  }

  private fun message(e: Throwable) = when (e) {
    is SecurityException -> "این PDF رمز دارد. اول رمزش را بردارید."
    is OutOfMemoryError -> "حافظه‌ی گوشی کافی نبود."
    is java.io.IOException -> if ("ENOSPC" in e.toString()) "فضای خالی گوشی کافی نیست." else "این فایل خراب است یا خوانده نمی‌شود."
    is IllegalStateException, is IllegalArgumentException -> e.message?.takeIf { m -> m.any { it in 'آ'..'ی' } } ?: "این کتاب تبدیل نشد."
    else -> "این کتاب تبدیل نشد."
  }

  private fun running(id: String) = !isStopped && library.book(id)?.working == true

  private suspend fun make(book: Book) {
    val id = book.id
    val chapters = read(book) ?: return checkStopped()
    check(chapters.isNotEmpty()) { "در این کتاب متنی پیدا نشد." }
    library.update(id) { b ->
      if (!b.working) return@update b
      val same = b.chapters.map { it.title } == chapters.map { it.title }
      b.copy(stage = Stage.SPEAKING, total = chapters.size, chapters = if (same) b.chapters else chapters.map { AudioChapter(it.title, 0.0, false) })
    }
    Models.voice(applicationContext, book.voice).use { voice ->
      for ((i, chapter) in chapters.withIndex()) {
        if (library.book(id)?.chapters?.get(i)?.ready == true && library.audio(id, i).exists()) continue
        show("${book.title}: فصل ${SpeechText.persianDigits(i + 1)} از ${SpeechText.persianDigits(chapters.size)}", i, chapters.size)
        library.update(id) { it.copy(done = i, fraction = 0f) }
        val seconds = speak(id, i, chapter, voice) ?: return checkStopped()
        library.update(id) { b -> b.copy(done = i + 1, chapters = b.chapters.mapIndexed { k, c -> if (k == i) c.copy(seconds = seconds, ready = true) else c }) }
      }
    }
    library.update(id) { it.copy(stage = Stage.DONE, done = chapters.size, fraction = 0f) }
  }

  private fun checkStopped() {
    if (isStopped) throw CancellationException("stopped")
  }

  private suspend fun read(book: Book): List<Chapter>? {
    val source = library.source(book)
    val parts = when (book.kind) {
      "txt" -> TextFiles.txt(source.readBytes())
      "epub" -> TextFiles.epub(source)
      else -> {
        val pdf = PdfBook(source, library.textDir(book.id))
        library.update(book.id) { if (it.working) it.copy(stage = Stage.READING, done = 0, total = 0) else it }  // else: stopped just now
        show("${book.title}: خواندن صفحه‌ها", 0, 0)
        var models: BookModels? = null
        val complete = try {
          pdf.read({ models ?: PdfBook.models(Models.dir(applicationContext), Models.threads).also { models = it } }) { done, total ->
            library.update(book.id) { it.copy(done = done, total = total) }
            running(book.id)
          }
        } finally {
          models?.close()
        }
        if (!complete) return null
        pdf.parts()
      }
    }
    return Chapters.of(parts)
  }

  /** The chapter's length in seconds, or null when it was stopped. */
  private fun speak(id: String, index: Int, chapter: Chapter, voice: Voice): Double? {
    val file = library.audio(id, index).apply { parentFile!!.mkdirs() }
    val lines = chapter.paragraphs.flatMap(SpeechText::utterances)
    AudioFile(file, Voice.SAMPLE_RATE).use { out ->
      out.silence(300)
      for ((k, u) in lines.withIndex()) {
        if (!running(id)) return null
        out.write(voice.speak(u.text))
        out.silence(u.pauseMs)
        library.update(id) { it.copy(fraction = (k + 1f) / lines.size) }
      }
      out.finish()
      return out.seconds
    }
  }

  private fun foreground(text: String, done: Int, total: Int): ForegroundInfo {
    val manager = applicationContext.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "ساخت کتاب صوتی", NotificationManager.IMPORTANCE_LOW))
    val open = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_book_wave)
      .setContentTitle("ساخت کتاب صوتی").setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
      .setProgress(total, done, total == 0).setContentIntent(open).build()
    return ForegroundInfo(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  }

  private suspend fun show(text: String, done: Int, total: Int) {
    try {
      setForeground(foreground(text, done, total))
    } catch (e: IllegalStateException) {
      Log.w("KetabGooya", "no foreground service now", e)  // started again in the background: goes on without one
    }
  }

  companion object {
    private const val CHANNEL = "maker"

    fun start(context: Context, id: String) {
      context.library.update(id) { it.copy(stage = Stage.WAITING, error = "", fraction = 0f) }
      // APPEND_OR_REPLACE: a book added while the worker is about to end still gets its turn
      WorkManager.getInstance(context).enqueueUniqueWork("maker", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<Maker>().build())
    }

    fun stop(context: Context, id: String) = context.library.update(id) { it.copy(stage = Stage.STOPPED, fraction = 0f) }
  }
}
