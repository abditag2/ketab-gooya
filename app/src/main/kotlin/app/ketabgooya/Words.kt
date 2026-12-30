package app.ketabgooya

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.ketabgooya.book.Draft
import app.ketabgooya.book.RareWords
import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Reading
import app.ketabgooya.voice.Readings
import app.ketabgooya.voice.Saying
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A rare word of a book: how it can be read, and what the person answered. */
data class RareWord(
  val word: String,
  val times: Int,  // in the book
  val sentence: String,  // where it stands
  val readings: List<Reading>,  // the likeliest first; one alone when the app is sure
  val answer: Saying? = null,
  val written: String = "",  // the answer in the person's own spelling
  val skipped: Boolean = false,
  val taken: Boolean = false,  // was looked at for sending, see Improve
) {
  /** What is gained by asking: how often it comes, times how unsure the app is. */
  val worth get() = times * (1 - readings[0].share)

  /** Which of the readings the answer is; null if none. */
  val choice get() = answer?.let { a -> readings.indices.find { readings[it].signs == a.signs && a.text == word } }

  companion object {
    /** How a word can be read, by the average of its places. Null if the reader does not find it there. */
    fun of(f: RareWords.Found, reader: Reader): RareWord? {
      if (reader.isJoined(f.word)) return null
      val odds = f.places.mapNotNull { u -> reader.odds(RareWords.read(u), f.word) }
      if (odds.isEmpty()) return null
      val mean = List(f.word.length) { k -> DoubleArray(Reader.SIGNS) { s -> odds.sumOf { it[k][s] } / odds.size } }
      return RareWord(f.word, f.times, RareWords.sentence(f), Readings.checked(f.word, Readings.likely(f.word, mean), reader.listed(f.word, mean.map { p -> p.indices.maxBy { p[it] } })))
    }
  }
}

/** The rare words of one book, in `words.json` of its folder. [letters]: how much of the book was looked through. */
data class BookWords(val letters: Int = 0, val hidden: Boolean = false, val words: List<RareWord> = emptyList()) {
  /** The words worth a question, also those that have an answer. */
  val asked get() = words.filter { it.answer != null || it.readings.size > 1 && it.readings[0].share < SURE }.sortedByDescending { it.worth }.take(MOST)
  val questions get() = if (hidden) emptyList() else asked.filter { it.answer == null && !it.skipped }

  /** How the voice shall say the words of this book. */
  fun sayings(): Map<String, Saying> = words.mapNotNull { w -> (w.answer ?: if (ONE_READING) Saying(w.word, w.readings[0].signs) else null)?.let { w.word to it } }.toMap()

  fun json(): String = JSONObject().put("letters", letters).put("hidden", hidden).put("words", JSONArray(words.map { w ->
    JSONObject().put("word", w.word).put("times", w.times).put("sentence", w.sentence).put("skipped", w.skipped).put("taken", w.taken).put("written", w.written)
      .put("readings", JSONArray(w.readings.map { JSONObject().put("signs", JSONArray(it.signs)).put("share", it.share) }))
      .apply { w.answer?.let { put("say", it.text); put("signs", JSONArray(it.signs)) } }
  })).toString()

  companion object {
    private const val MOST = 15
    private const val SURE = 0.95

    /** Not used yet: rare words that nobody answered are said the same way everywhere, by the average of their places. Whether that helps is being measured. */
    private const val ONE_READING = false

    fun of(json: String): BookWords = JSONObject(json).run {
      BookWords(getInt("letters"), getBoolean("hidden"), objects(getJSONArray("words")).map { w ->
        RareWord(
          w.getString("word"), w.getInt("times"), w.getString("sentence"),
          objects(w.getJSONArray("readings")).map { Reading(numbers(it.getJSONArray("signs")), it.getDouble("share")) },
          if (w.has("say")) Saying(w.getString("say"), numbers(w.getJSONArray("signs"))) else null,
          w.getString("written"), w.getBoolean("skipped"), w.getBoolean("taken"),
        )
      })
    }

    private fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }
    private fun numbers(a: JSONArray) = List(a.length()) { a.getInt(it) }
  }
}

/** "How is this said?": the rare words of every book, found by [Scan] while the book is being made, and the answers to them. */
class Words(private val context: Context) {
  private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
  private val books = HashMap<String, MutableStateFlow<BookWords>>()

  /** Whether the app may ask at all. */
  var ask by mutableStateOf(prefs.getBoolean("askWords", true))
    private set

  fun changeAsk(value: Boolean) {
    ask = value
    prefs.edit { putBoolean("askWords", value) }
  }

  private fun file(id: String) = File(context.library.dir(id), "words.json")

  private fun state(id: String) = synchronized(this) {
    books.getOrPut(id) { MutableStateFlow(file(id).takeIf { it.exists() }?.let { f -> runCatching { BookWords.of(f.readText()) }.getOrNull() } ?: BookWords()) }
  }

  fun of(id: String): StateFlow<BookWords> = state(id)

  fun update(id: String, change: (BookWords) -> BookWords): Unit = synchronized(this) {
    if (context.library.book(id) == null) return
    val state = state(id)
    state.value = change(state.value)
    val part = File(file(id).path + ".part")
    part.writeText(state.value.json())
    part.renameTo(file(id))
  }

  private fun change(id: String, word: String, change: (RareWord) -> RareWord) = update(id) { b -> b.copy(words = b.words.map { if (it.word == word) change(it) else it }) }

  /** From now on [word] is said so in this book. Null takes the answer back. */
  fun answer(id: String, word: String, say: Saying?, written: String = "") = change(id, word) { it.copy(answer = say, written = written, skipped = false) }
  fun skip(id: String, word: String) = change(id, word) { it.copy(skipped = true) }

  /** Asks about it again. */
  fun ask(id: String, word: String) = change(id, word) { it.copy(answer = null, written = "", skipped = false) }.also { update(id) { it.copy(hidden = false) } }

  /** No more questions about this book. */
  fun hide(id: String) = update(id) { it.copy(hidden = true) }

  /** The corrections for all books, and the answers for this one. What the person wrote in the settings is the stronger. */
  fun sayings(id: String): Map<String, Saying> = of(id).value.sayings() + context.library.corrections.value.mapValues { Saying(it.value) }

  companion object {
    /** Looks for rare words in what was read of the book so far, in work of its own. Again when twice as much is there, and when all is. */
    fun scan(context: Context, id: String, draft: Draft) {
      val now = context.words.of(id).value
      val letters = draft.chapters.sumOf { it.letters }
      if (!context.words.ask || now.hidden || letters <= now.letters || !draft.complete && letters < now.letters * 2) return
      WorkManager.getInstance(context).enqueueUniqueWork("words-$id", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<Scan>().setInputData(workDataOf("id" to id)).build())
    }
  }

  /**
   * One slow thread that leaves the making of the audio alone: about a minute at most, with a vowel reader of its own. A phone that is short of
   * memory is not troubled with it.
   */
  class Scan(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
      val before = Process.getThreadPriority(Process.myTid())
      Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
      try {
        scan(inputData.getString("id")!!)
      } catch (e: Exception) {
        Log.w("KetabGooya", "rare words", e)
      } finally {
        Process.setThreadPriority(before)
      }
      return Result.success()
    }

    private fun scan(id: String) {
      val context = applicationContext
      val start = System.nanoTime()
      val chapters = Draft(File(context.library.textDir(id), "chapters.json")).chapters
      if (chapters.sumOf { it.letters } <= context.words.of(id).value.letters) return  // was done just before
      val known = context.assets.open("known_words.txt").bufferedReader().useLines { it.toHashSet() }
      val found = RareWords.find(chapters.flatMap { it.paragraphs }, known, CANDIDATES)
      val had = context.words.of(id).value.words.map { it.word } + context.library.corrections.value.keys
      val fresh = found.filter { it.word !in had }
      if (fresh.isNotEmpty() && shortOfMemory()) return
      val new = if (fresh.isEmpty()) emptyList() else read(fresh)
      val times = found.associate { it.word to it.times }
      context.words.update(id) { b -> b.copy(letters = chapters.sumOf { it.letters }, words = b.words.map { it.copy(times = times[it.word] ?: it.times) } + new) }
      Log.i("KetabGooya", "rare words: ${found.size} found, ${new.size} read, ${(System.nanoTime() - start) / 1_000_000} ms")
    }

    private fun shortOfMemory() = ActivityManager.MemoryInfo().also { applicationContext.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.run { lowMemory || availMem < FREE }

    private fun read(found: List<RareWords.Found>): List<RareWord> = Reader(Models.dir(applicationContext), 1).use { reader ->
      val end = System.nanoTime() + LONGEST
      found.takeWhile { !isStopped && System.nanoTime() < end }.mapNotNull { RareWord.of(it, reader) }
    }

    private companion object {
      const val CANDIDATES = 30
      const val LONGEST = 60_000_000_000  // nanoseconds
      const val FREE = 700_000_000L  // bytes
    }
  }
}
