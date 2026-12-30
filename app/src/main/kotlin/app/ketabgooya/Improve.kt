package app.ketabgooya

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Helps the reader get better, for those who said "yes": the rare words of their books, each with its one sentence and their answer, go to [address], from
 * where the lessons of the next reader are made. Never the book's name, nor anything about the person or the phone; see docs/IMPROVE.md.
 *
 * There is no such address yet. While it is empty nobody is asked and nothing of this is seen.
 */
object Improve {
  private val address = BuildConfig.IMPROVE_URL.takeIf { it.startsWith("https://") || BuildConfig.DEBUG && it.startsWith("http://localhost") }
  val possible get() = address != null

  private const val WORK = "improve"
  private const val ANSWERS = 3  // before the question is put

  /** Whether to ask now: once, and only somebody who has answered some words. */
  fun asks(context: Context, answers: Int) = possible && answers >= ANSWERS && context.outbox.content.value.consent == Consent.UNASKED

  fun decide(context: Context, yes: Boolean) {
    context.outbox.decide(yes)
    if (yes) plan(context) else WorkManager.getInstance(context).cancelUniqueWork(WORK)
  }

  /** Puts the words that are settled into the outbox and sees to it that they go, some time when the phone has nothing to lose. */
  fun plan(context: Context) {
    if (!possible || context.outbox.content.value.consent != Consent.YES) return
    for (book in context.library.books.value) {
      val words = context.words.of(book.id).value
      val over = words.hidden || book.stage == Stage.DONE  // no more questions about this book
      val settled = words.asked.filter { !it.taken && (over || it.skipped || it.answer != null) }.ifEmpty { continue }
      context.outbox.add(settled.mapNotNull { Outbox.item(it, book.title, BuildConfig.VERSION_NAME, Models.VERSION) })
      val taken = settled.map { it.word }.toSet()
      context.words.update(book.id) { b -> b.copy(words = b.words.map { if (it.word in taken) it.copy(taken = true) else it }) }
    }
    if (context.outbox.content.value.waiting.isNotEmpty()) enqueue(context, ExistingWorkPolicy.KEEP)
  }

  private fun enqueue(context: Context, policy: ExistingWorkPolicy) {
    val request = OneTimeWorkRequestBuilder<Send>()
      .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresBatteryNotLow(true).setRequiredNetworkType(NetworkType.UNMETERED).build())
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
    if (!BuildConfig.DEBUG) request.setInitialDelay(Random.nextLong(2 * 60, 24 * 60), TimeUnit.MINUTES)  // so that the few words of one time do not come right after those of another
    WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request.build())
  }

  /** Sends a few words. If it fails nobody hears of it; the words wait for the next time. */
  class Send(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
      val outbox = applicationContext.outbox
      val batch = outbox.batch().ifEmpty { return Result.success() }
      try {
        post(address ?: return Result.success(), batch)
      } catch (e: IOException) {
        Log.i("KetabGooya", "not sent: $e")
        return Result.retry()
      }
      outbox.sent(batch, System.currentTimeMillis())
      if (outbox.batch().isNotEmpty()) enqueue(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
      return Result.success()
    }
  }

  /** With Samples.kt this is all of the app that goes online. */
  fun post(address: String, batch: List<String>) {
    val c = URL(address).openConnection() as HttpURLConnection
    try {
      c.connectTimeout = 15_000
      c.readTimeout = 30_000
      c.instanceFollowRedirects = false
      c.requestMethod = "POST"
      c.doOutput = true
      c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
      c.setRequestProperty("User-Agent", "KetabGooya")  // the usual one names the phone
      c.setRequestProperty("Accept-Language", "")
      c.outputStream.use { it.write(batch.joinToString(",", "[", "]").toByteArray()) }
      if (c.responseCode !in 200..299) throw IOException("answer ${c.responseCode}")
    } finally {
      c.disconnect()
    }
  }
}

val Context.outbox get() = (applicationContext as App).outbox

/** Not among the files that a backup takes along. */
fun outbox(context: Context) = Outbox(File(context.noBackupFilesDir, "outbox"))
