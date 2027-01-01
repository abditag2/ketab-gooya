package app.ketabgooya

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.ketabgooya.book.Chapter
import app.ketabgooya.book.Draft
import app.ketabgooya.book.OneSound
import app.ketabgooya.book.PdfBook
import app.ketabgooya.book.SpeechText
import app.ketabgooya.book.SpeechText.persianDigits
import app.ketabgooya.book.TextFiles
import app.ketabgooya.book.TurnedLetters
import app.ketabgooya.voice.Breaths
import app.ketabgooya.voice.EnglishPhonemizer
import app.ketabgooya.voice.FrontEnd
import app.ketabgooya.voice.Narrator
import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Voice
import io.github.saeidh.ketab.core.book.BookModels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.roundToInt

/** The bundled models as files, which is how ONNX Runtime loads them without filling the Java heap. */
object Models {
  const val VERSION = 7  // goes up when the files change

  /** The good voice takes about 1 GB of memory at work. A phone that has too little reads with the older, lighter one. */
  private const val GOOD_VOICE = 3_400_000_000
  /** With the checker, which hears every sentence and has wrong words said again, it takes about 1.5 GB. */
  private const val CHECKER = 5_200_000_000

  @Synchronized
  fun dir(context: Context): File {
    val dir = File(context.noBackupFilesDir, "models-$VERSION").apply { mkdirs() }
    dir.parentFile!!.listFiles { f -> f.name.startsWith("models-") && f != dir }?.forEach { it.deleteRecursively() }
    val names = context.assets.list("models").orEmpty()
    val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem
    val other = if ("big_voice.onnx" in names && memory >= GOOD_VOICE) "pocket_" else "big_"  // the voice that is not used here
    for (name in names) {
      val file = File(dir, name)
      if (name.startsWith(other) || name == "ear.onnx" && memory < CHECKER) continue
      if (file.exists()) continue
      val part = File(dir, "$name.part")
      context.assets.open("models/$name").use { i -> part.outputStream().use { i.copyTo(it) } }
      check(part.renameTo(file))
    }
    return dir
  }

  /** Phones slow down when every core is busy; the fast cores are usually at most four. */
  val threads get() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

  /** [book]: the one whose words are said as its reader answered. */
  fun voice(context: Context, book: String): Narrator {
    val dir = dir(context)
    val breaths = File(dir, "breaths.tsv").takeIf { it.exists() }?.useLines { Breaths(it) }
    val names = OneSound(File(context.library.textDir(book), "names.tsv")) { Words.known(context) }
    return Narrator.open(dir, FrontEnd(Reader(dir, threads), { context.words.sayings(book) }, breaths, names) { EnglishPhonemizer.loadFromAssets(context) }, threads)
  }
}

/** Makes the audio of the waiting books, one after another. Every finished page and chapter is kept if it is stopped. */
class Maker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  private val library = context.library

  override suspend fun getForegroundInfo() = foreground("کتاب گویا", 0f)

  override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
    active = true
    try {
      makeAll()
    } finally {
      active = false
    }
    Improve.plan(applicationContext)
    wake(applicationContext)  // what is left waits for the charger, or came just now
    Result.success()
  }

  private suspend fun makeAll() {
    while (true) {
      val book = library.books.value.filter { it.working && Power.allows(it) }.run { lastOrNull { it.stage == Stage.MAKING } ?: lastOrNull() } ?: break
      try {
        make(book)
      } catch (e: CancellationException) {
        throw e  // stopped by the system: WorkManager starts it again and it goes on from there
      } catch (e: Throwable) {
        Log.e("KetabGooya", "could not make ${book.id}", e)
        library.update(book.id) { if (it.run == book.run) it.copy(stage = Stage.FAILED, error = message(e)) else it }
      }
    }
  }

  private fun message(e: Throwable) = when (e) {
    is SecurityException -> "این PDF رمز دارد. اول رمزش را بردارید."
    is OutOfMemoryError -> "حافظه‌ی گوشی کافی نبود."
    is java.io.IOException -> if ("ENOSPC" in e.toString()) "فضای خالی گوشی کافی نیست." else "این فایل خراب است یا خوانده نمی‌شود."
    is IllegalStateException, is IllegalArgumentException -> e.message?.takeIf { m -> m.any { it in 'آ'..'ی' } } ?: "این کتاب تبدیل نشد."
    else -> "این کتاب تبدیل نشد."
  }

  private fun running(b: Book) = !isStopped && library.book(b.id).let { it != null && it.working && it.run == b.run && Power.allows(it) }

  /** Changes the book unless it was stopped, deleted or started anew meanwhile. */
  private fun update(b: Book, change: (Book) -> Book) = library.update(b.id) { if (it.working && it.run == b.run) change(it) else it }

  /** Reads until a chapter is complete, says it, and reads on: the first chapter is there long before the last page. */
  private suspend fun make(book: Book) {
    update(book) { it.copy(stage = Stage.MAKING) }
    val source = library.source(book)
    val draft = Draft(File(library.textDir(book.id), "chapters.json"))
    val pdf = if (book.kind == "pdf") PdfBook(source, library.textDir(book.id), Models.dir(applicationContext)) else null
    var models: BookModels? = null
    var voice: Narrator? = null
    var read = if (draft.complete) 1f else 0f  // share of the pages
    var shown = 0

    // Until the first chapter is there the bar is about that chapter alone, then about the whole book.
    var first = library.book(book.id)?.ready.isNullOrEmpty()
    var before = 0f

    // How long it has been speaking, to tell how long it will take.
    var since = 0L
    var until = 0.0

    suspend fun progress(spoken: Double) {
      val known = if (draft.complete) 1.0 else (draft.nextPage.toDouble() / pages).coerceIn(0.01, 1.0)
      val worked = (SystemClock.elapsedRealtime() - since) / 1000.0
      if (since > 0 && worked > 60 && spoken > until) left = (draft.letters / known - spoken) * worked / (spoken - until)
      val p = if (textFirst(book, draft)) read else if (first) {
        val c = draft.spoken.firstOrNull()
        if (c == null) 0.5f * (1 - exp(-read * pages / 10)) else before + (1 - before) * (spoken / c.letters).toFloat()
      } else {
        (READING * read + (1 - READING) * spoken * known / maxOf(1, draft.letters)).toFloat()
      }.coerceIn(0f, 0.99f)
      if (first && draft.spoken.isEmpty()) before = p
      update(book) { it.copy(progress = maxOf(it.progress, p)) }
      if ((p * 100).toInt() != shown) {
        shown = (p * 100).toInt()
        show(book.title, p)
      }
    }

    show(book.title, book.progress)
    try {
      var next = 0
      var spoken = 0.0
      while (running(book)) {
        if (draft.complete) models = models?.close().let { null }  // the pages are read: their networks make room
        if (draft.complete && wantsText(book) && !giveText(book)) return
        while (next < draft.spoken.size && !textFirst(book, draft)) {
          val chapter = draft.spoken[next]
          val known = library.book(book.id)?.chapters?.getOrNull(next)
          if (known?.ready != true || !library.audio(book.id, next).exists()) {
            update(book) { b -> b.copy(chapters = b.chapters.take(next) + AudioChapter(chapter.title, 0.0, false)) }
            val v = voice ?: Models.voice(applicationContext, book.id).also { voice = it; speaker = it }
            v.front.meet(draft.spoken.flatMap { it.paragraphs }) { running(book) }
            val seconds = speak(book, draft, next, chapter, v) {
              progress(spoken + it * chapter.letters)
              if (since == 0L) { since = SystemClock.elapsedRealtime(); until = spoken + it * chapter.letters }
            }
            if (seconds == null) {
              if (!running(book)) return checkStopped()
              break  // the whole text is wanted first; this chapter is said again later
            }
            update(book) { b -> b.copy(progress = if (first) 0f else b.progress, chapters = b.chapters.take(next) + AudioChapter(chapter.title, seconds, true)) }
            if (first) shown = 0
            first = false
          }
          spoken += chapter.letters
          next++
        }
        if (draft.complete) {
          check(draft.spoken.isNotEmpty()) { Library.NOT_PERSIAN }
          if (next == draft.spoken.size) break
          continue
        }
        if (pdf == null) {
          draft.add(TurnedLetters.mend(if (book.kind == "epub") TextFiles.epub(source) else TextFiles.txt(source.readBytes()), Models.dir(applicationContext)), 0, true)
        } else {
          val more = pdf.read(draft, { models ?: PdfBook.models(Models.dir(applicationContext), Models.threads).also { models = it } }) { done, total ->
            pages = total
            read = done.toFloat() / total
            runBlocking { progress(spoken) }
            running(book)
          }
          if (!more) return checkStopped()
        }
        Words.scan(applicationContext, book.id, draft)
        check(draft.chapters.isNotEmpty() || !draft.complete) { "در این کتاب متنی پیدا نشد." }
      }
      if (!running(book)) return checkStopped()
      update(book) { it.copy(stage = Stage.DONE, progress = 1f) }
    } finally {
      models?.close()
      pdf?.close()
      left = null
      speaker = null
      voice?.close()
    }
  }

  private fun wantsText(b: Book) = library.book(b.id)?.textFirst.let { it != null && it != TextFirst.NO }

  private fun textFirst(b: Book, draft: Draft) = !draft.complete && wantsText(b)

  /** Saves the EPUB that was asked for and says so. False if that was all that was wanted. */
  private fun giveText(b: Book): Boolean {
    val now = library.book(b.id) ?: return false
    val uri = runCatching { library.saveEpub(now) }.onFailure { Log.e("KetabGooya", "epub", it) }.getOrNull()
    val open = PendingIntent.getActivity(applicationContext, 1, if (uri != null) epubIntent(uri) else Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val n = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_book_wave).setContentTitle(b.title)
      .setContentText(if (uri != null) "کتاب برای خواندن آماده شد. در پوشه‌ی Download است." else "کتاب ذخیره نشد. شاید گوشی جای خالی ندارد.")
      .setAutoCancel(true).setContentIntent(open).build()
    applicationContext.getSystemService(NotificationManager::class.java).notify(b.id, 2, n)
    val only = now.textFirst == TextFirst.ONLY
    update(b) { it.copy(textFirst = TextFirst.NO, progress = 0f, stage = if (only) Stage.STOPPED else it.stage) }
    return !only
  }

  private var pages = 1

  private fun checkStopped() {
    if (isStopped) throw CancellationException("stopped")
  }

  /** The chapter's length in seconds, or null when it was stopped. */
  private suspend fun speak(book: Book, draft: Draft, index: Int, chapter: Chapter, voice: Narrator, onPart: suspend (Double) -> Unit): Double? {
    val file = library.audio(book.id, index).apply { parentFile!!.mkdirs() }
    val all = chapter.paragraphs.flatMap(SpeechText::utterances)
    Takes(file, Voice.SAMPLE_RATE).use { out ->
      val lines = all.drop(out.lines)  // what was said before a stop is kept
      val spoken = StringBuilder(out.text)
      if (out.lines == 0) out.silence(300)
      for ((k, u) in lines.withIndex()) {
        if (!running(book) || textFirst(book, draft)) return null
        spoken.append((out.seconds * 1000).toInt()).append('\t').append(u.text.replace('\n', ' ')).append(if (u.pauseMs == SpeechText.PAUSE_PARAGRAPH) "\t¶\n" else "\n")
        val began = SystemClock.elapsedRealtime()
        out.write(voice.speak(u.text, u.before, u.after))
        out.silence(u.pauseMs)
        if (out.length >= TAKE) out.keep(spoken.toString())
        Power.rest(applicationContext, SystemClock.elapsedRealtime() - began)
        onPart((all.size - lines.size + k + 1.0) / all.size)
      }
      library.spoken(book.id, index).writeText(spoken.toString())
      out.finish()
      return out.seconds
    }
  }

  private fun foreground(title: String, progress: Float): ForegroundInfo {
    val manager = applicationContext.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "ساخت کتاب صوتی", NotificationManager.IMPORTANCE_LOW))
    val open = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = NotificationCompat.Builder(applicationContext, CHANNEL).setSmallIcon(R.drawable.ic_book_wave)
      .setContentTitle(title).setContentText("در حال ساخت کتاب صوتی" + left?.let { " • ${about(it)} مانده" }.orEmpty()).setOngoing(true).setOnlyAlertOnce(true)
      .setProgress(100, (progress * 100).toInt(), progress == 0f).setSilent(true).setContentIntent(open).build()
    return ForegroundInfo(1, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  }

  private suspend fun show(title: String, progress: Float) {
    try {
      setForeground(foreground(title, progress))
    } catch (e: IllegalStateException) {
      Log.w("KetabGooya", "no foreground service now", e)  // started again in the background: goes on without one
    }
  }

  companion object {
    private const val CHANNEL = "maker"
    private const val READING = 0.05f  // reading's share of the work
    private const val TAKE = 40.0  // seconds of speech; no more than that is lost when the work is stopped

    /** The voice that is making a book now. It can say a word in between ([Narrator.word]); a second one would take too much memory. */
    var speaker by mutableStateOf<Narrator?>(null)
      private set

    /** Seconds until the book that is being made is done, once that can be told. */
    var left by mutableStateOf<Double?>(null)
      private set

    /** A long time in round words. */
    fun about(seconds: Double): String {
      val minutes = seconds / 60
      return if (minutes < 8) "چند دقیقه" else if (minutes < 95) "حدود ${persianDigits((minutes / 10).roundToInt() * 10)} دقیقه" else "حدود ${persianDigits((minutes / 60).roundToInt())} ساعت"
    }

    @Volatile private var active = false  // a Maker is at work now, rather than waiting for its turn after a stop

    fun start(context: Context, id: String) {
      context.library.update(id) { it.copy(stage = Stage.WAITING, onBattery = it.working && it.onBattery, error = "", run = it.run + 1) }
      if (context.library.book(id)?.let(Power::holds) == true) Power.ask = id
      wake(context)
    }

    /** Goes on with unfinished books, now or at the charger. Work in progress is left alone: it takes the next book by itself. */
    @Synchronized
    fun wake(context: Context) {
      val waiting = context.library.books.value.filter { it.working }
      if (active || waiting.isEmpty()) return
      if (waiting.any(Power::allows)) enqueue(context) else Power.wait(context)
    }

    private fun enqueue(context: Context) {
      WorkManager.getInstance(context).enqueueUniqueWork(
        "maker", ExistingWorkPolicy.REPLACE,
        // After a stop the system waits before it goes on, by default twice as long each time, up to hours.
        OneTimeWorkRequestBuilder<Maker>().setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS).build(),
      )
    }

    /** Reads the rest of the book's text and then saves it as an EPUB file; the audio waits for that long. */
    fun wantText(context: Context, id: String) {
      val b = context.library.book(id) ?: return
      context.library.update(id) { it.copy(progress = 0f, textFirst = if (b.working) TextFirst.THEN_AUDIO else TextFirst.ONLY) }
      if (b.working) wake(context) else start(context, id)
    }

    /** For the reading apps on the phone; this app can open EPUB files too, but would make audio of it. */
    fun epubIntent(uri: Uri): Intent = Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, Library.EPUB).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "خواندن با")
      .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName("app.ketabgooya", MainActivity::class.java.name)))

    fun stop(context: Context, id: String) = context.library.update(id) { if (it.working) it.copy(stage = Stage.STOPPED, textFirst = TextFirst.NO) else it }
  }
}
