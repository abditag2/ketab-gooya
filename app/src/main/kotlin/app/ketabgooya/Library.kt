package app.ketabgooya

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import app.ketabgooya.voice.VoiceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class App : Application() {
  val library by lazy { Library(this) }
}

val Context.library get() = (applicationContext as App).library

enum class Stage { WAITING, READING, SPEAKING, DONE, STOPPED, FAILED }

data class AudioChapter(val title: String, val seconds: Double, val ready: Boolean)

data class Book(
  val id: String,
  val title: String,
  val kind: String,  // pdf, epub or txt
  val voice: VoiceId,
  val stage: Stage = Stage.WAITING,
  val done: Int = 0,  // pages or chapters, by stage
  val total: Int = 0,
  val fraction: Float = 0f,  // of the chapter being spoken
  val chapters: List<AudioChapter> = emptyList(),
  val error: String = "",
) {
  val working get() = stage == Stage.WAITING || stage == Stage.READING || stage == Stage.SPEAKING
}

/** The books, each in its own folder: `source.<kind>`, `book.json`, `text/` (pages read from a PDF), `audio/`. */
class Library(private val context: Context) {
  private val root = File(context.filesDir, "books").apply { mkdirs() }
  private val state = MutableStateFlow(load())
  val books: StateFlow<List<Book>> = state

  private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
  private val fixes = MutableStateFlow(loadFixes())

  /** Words the reader corrected: as printed to as it should be said. */
  val corrections: StateFlow<Map<String, String>> = fixes

  fun dir(id: String) = File(root, id)
  fun source(b: Book) = File(dir(b.id), "source.${b.kind}")
  fun textDir(id: String) = File(dir(id), "text")
  fun audio(id: String, chapter: Int) = File(dir(id), "audio/%03d.m4a".format(chapter + 1))
  fun book(id: String) = state.value.find { it.id == id }

  /** Copies a file into the library. Throws [IllegalArgumentException] with a message for the reader. */
  fun add(uri: Uri): Book {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
      if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: "کتاب"
    val id = UUID.randomUUID().toString()
    val part = File(dir(id).apply { mkdirs() }, "source.part")
    try {
      requireNotNull(context.contentResolver.openInputStream(uri)) { "فایل باز نشد." }.use { i -> part.outputStream().use { i.copyTo(it) } }
      val kind = kind(part, name)
      val book = Book(id, name.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "کتاب" }.take(120), kind, VoiceId.MANA, Stage.STOPPED)
      check(part.renameTo(source(book)))
      synchronized(this) {
        save(book)
        state.value = listOf(book) + state.value
      }
      return book
    } catch (e: Throwable) {
      dir(id).deleteRecursively()
      throw e
    }
  }

  private fun kind(file: File, name: String): String {
    val head = ByteArray(1024)
    val n = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
    require(n > 0) { "این فایل خالی است." }
    val s = String(head, 0, n, Charsets.ISO_8859_1)
    return when {
      "%PDF-" in s -> "pdf"
      s.startsWith("PK") && "epub" in s + name.lowercase() -> "epub"
      name.lowercase().endsWith(".txt") -> "txt"
      else -> throw IllegalArgumentException("فقط PDF، EPUB و TXT پشتیبانی می‌شود.")
    }
  }

  fun update(id: String, change: (Book) -> Book): Unit = synchronized(this) {
    val old = book(id) ?: return@synchronized
    val new = change(old)
    if (new.copy(fraction = 0f) != old.copy(fraction = 0f)) save(new)
    state.value = state.value.map { if (it.id == id) new else it }
  }

  fun delete(id: String) = synchronized(this) {
    state.value = state.value.filter { it.id != id }
    dir(id).deleteRecursively()
  }

  /** Forgets the audio, so the book can be made again with another voice; the read pages stay. */
  fun clearAudio(id: String) {
    File(dir(id), "audio").deleteRecursively()
    update(id) { it.copy(chapters = emptyList()) }
  }

  fun correct(word: String, say: String?) {
    fixes.value = if (say.isNullOrBlank()) fixes.value - word.trim() else fixes.value + (word.trim() to say.trim())
    prefs.edit().putString("corrections", JSONObject(fixes.value).toString()).apply()
  }

  private fun loadFixes(): Map<String, String> {
    val o = JSONObject(prefs.getString("corrections", "{}")!!)
    return o.keys().asSequence().associateWith { o.getString(it) }
  }

  /** Copies the finished chapters to Music/کتاب گویا/<title>, where any player finds them. Returns how many. */
  fun export(b: Book): Int {
    val resolver = context.contentResolver
    val folder = b.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trim('.').ifEmpty { "کتاب" }.take(60)
    var count = 0
    b.chapters.forEachIndexed { i, c ->
      val file = audio(b.id, i)
      if (!c.ready || !file.exists()) return@forEachIndexed
      val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, "%03d - %s.m4a".format(i + 1, c.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").take(50).trim()))
        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
        put(MediaStore.Audio.Media.TITLE, c.title)
        put(MediaStore.Audio.Media.ALBUM, b.title)
        put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/کتاب گویا/$folder")
        put(MediaStore.Audio.Media.IS_PENDING, 1)
      }
      val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)) { "ذخیره نشد." }
      try {
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        count++
      } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
      }
    }
    return count
  }

  private fun save(b: Book) {
    val file = File(dir(b.id), "book.json")
    val tmp = File(file.path + ".part")
    tmp.writeText(JSONObject().apply {
      put("title", b.title); put("kind", b.kind); put("voice", b.voice.name); put("stage", b.stage.name)
      put("done", b.done); put("total", b.total); put("error", b.error)
      put("chapters", JSONArray(b.chapters.map { JSONObject().put("title", it.title).put("seconds", it.seconds).put("ready", it.ready) }))
    }.toString())
    tmp.renameTo(file)
  }

  private fun load(): List<Book> = root.listFiles().orEmpty().map { File(it, "book.json") }.filter { it.exists() }
    .sortedByDescending { File(it.parentFile, "book.json").lastModified() }
    .mapNotNull { file ->
      runCatching {
        val o = JSONObject(file.readText())
        val c = o.getJSONArray("chapters")
        Book(
          file.parentFile!!.name, o.getString("title"), o.getString("kind"), VoiceId.valueOf(o.getString("voice")),
          Stage.valueOf(o.getString("stage")), o.getInt("done"), o.getInt("total"), 0f,
          List(c.length()) { c.getJSONObject(it).run { AudioChapter(getString("title"), getDouble("seconds"), getBoolean("ready")) } },
          o.optString("error"),
        )
      }.getOrNull()
    }
}
