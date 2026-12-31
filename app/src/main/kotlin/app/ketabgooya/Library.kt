package app.ketabgooya

import android.app.Application
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import app.ketabgooya.book.Chapter
import app.ketabgooya.book.Chapters
import app.ketabgooya.book.Draft
import app.ketabgooya.book.Epub
import app.ketabgooya.book.TextFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.UUID

class App : Application() {
  val library by lazy { Library(this) }
  val player by lazy { Player(this) }
  val words by lazy { Words(this) }
  val outbox by lazy { outbox(this) }

  override fun attachBaseContext(base: Context) {
    super.attachBaseContext(base)
    // Before anything of ONNX Runtime starts: its official build would otherwise report to Microsoft (its docs/Privacy.md).
    Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
  }

  override fun onCreate() {
    super.onCreate()
    Power.watch(this)
  }
}

val Context.library get() = (applicationContext as App).library
val Context.player get() = (applicationContext as App).player
val Context.words get() = (applicationContext as App).words

/** Whether the book's text was asked for as an EPUB file: read all of it first, and then go on with the audio or not. */
enum class TextFirst { NO, THEN_AUDIO, ONLY }

enum class Stage { WAITING, MAKING, DONE, STOPPED, FAILED }

data class AudioChapter(val title: String, val seconds: Double, val ready: Boolean)

/** [at] is its place in the chapter in milliseconds. */
data class Sentence(val at: Int, val text: String, val endsParagraph: Boolean)

data class Book(
  val id: String,
  val title: String,
  val kind: String,  // pdf, epub or txt
  val stage: Stage = Stage.WAITING,
  val onBattery: Boolean = false,  // the reader wants it made without a charger
  val progress: Float = 0f,  // of making the whole book
  val chapters: List<AudioChapter> = emptyList(),
  val error: String = "",
  val textFirst: TextFirst = TextFirst.NO,
  val from: String = "",  // the sample book it was made from
  val run: Int = 0,  // goes up when making starts anew, so that older work knows it is over; not saved
) {
  val working get() = stage == Stage.WAITING || stage == Stage.MAKING

  /** The chapters that can be heard: all before the first that is not ready. */
  val ready get() = chapters.takeWhile { it.ready }
}

/** The books, each in its own folder: `source.<kind>`, `book.json`, `text/` (what was read), `audio/`. */
class Library(private val context: Context) {
  private val root = File(context.filesDir, "books").apply { mkdirs() }
  private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
  private val state: MutableStateFlow<List<Book>>
  val books: StateFlow<List<Book>>

  init {
    addSample()
    state = MutableStateFlow(load())
    books = state
  }

  private val fixes = MutableStateFlow(loadFixes())

  /** Words the reader corrected: as printed to as it should be said. */
  val corrections: StateFlow<Map<String, String>> = fixes

  fun dir(id: String) = File(root, id)
  fun source(b: Book) = File(dir(b.id), "source.${b.kind}")
  fun textDir(id: String) = File(dir(id), "text")
  fun audio(id: String, chapter: Int) = File(dir(id), "audio/%03d.m4a".format(chapter + 1))
  fun spoken(id: String, chapter: Int) = File(dir(id), "audio/%03d.txt".format(chapter + 1))

  /** What the voice was given to say in a chapter, sentence by sentence. */
  fun text(id: String, chapter: Int): List<Sentence> = spoken(id, chapter).takeIf { it.exists() }?.readLines().orEmpty().map { it.split('\t') }
    .filter { it.size > 1 }.map { Sentence(it[0].toInt(), it[1], it.size > 2) }

  fun book(id: String) = state.value.find { it.id == id }

  /** Puts the short story from the assets in a new library, ready to be heard. Once: who deletes it does not get it again. */
  private fun addSample() {
    if (prefs.getBoolean("sample", false)) return
    if (root.list().isNullOrEmpty()) runCatching {
      for (path in listOf("", "/audio")) {
        val to = File(dir(SAMPLE), path).apply { mkdirs() }
        for (name in context.assets.list("sample$path").orEmpty().filter { '.' in it }.sortedBy { it == "book.json" }) {
          context.assets.open("sample$path/$name").use { i -> File(to, name).outputStream().use { i.copyTo(it) } }
        }
      }
    }.onFailure { dir(SAMPLE).deleteRecursively() }
    prefs.edit().putBoolean("sample", true).apply()
  }

  /** True the first three times the app is opened. */
  fun isNewHere(): Boolean {
    val opened = prefs.getInt("opened", 0)
    if (opened < 3) prefs.edit().putInt("opened", opened + 1).apply()
    return opened < 3
  }

  /** Copies a file into the library, or finds the book when it is already there. Throws [IllegalArgumentException] with a message for the reader. */
  fun add(uri: Uri): Book {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
      if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: "کتاب"
    return add(name) { to -> requireNotNull(context.contentResolver.openInputStream(uri)) { "فایل باز نشد." }.use { i -> to.outputStream().use { i.copyTo(it) } } }
  }

  /** Downloads a sample book into the library. */
  fun add(sample: Sample, progress: (Float) -> Unit): Book = add(sample.file, sample.id) { Samples.download(sample, it, progress) }

  private fun add(name: String, from: String = "", copy: (File) -> Unit): Book {
    val id = UUID.randomUUID().toString()
    val part = File(dir(id).apply { mkdirs() }, "source.part")
    try {
      copy(part)
      val kind = kind(part, name)
      state.value.find { source(it).length() == part.length() && source(it).inputStream().buffered().use { a -> part.inputStream().buffered().use { b -> same(a, b) } } }?.let {
        dir(id).deleteRecursively()
        if (from.isNotEmpty()) update(it.id) { b -> b.copy(from = from) }
        return it
      }
      val book = Book(id, title(name), kind, from = from)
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

  private fun same(a: java.io.InputStream, b: java.io.InputStream): Boolean {
    while (true) {
      val x = a.read()
      if (x != b.read()) return false
      if (x < 0) return true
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
    if (new.copy(progress = 0f) != old.copy(progress = 0f)) save(new)
    state.value = state.value.map { if (it.id == id) new else it }
  }

  fun delete(id: String) = synchronized(this) {
    state.value = state.value.filter { it.id != id }
    dir(id).deleteRecursively()
  }

  /** Forgets the audio so that the book is made again; what was read of it stays. */
  fun remake(id: String) = synchronized(this) {
    update(id) { it.copy(stage = Stage.WAITING, onBattery = false, progress = 0f, chapters = emptyList(), error = "", run = it.run + 1) }
    File(dir(id), "audio").deleteRecursively()
  }

  fun correct(word: String, say: String?) {
    fixes.value = if (say.isNullOrBlank()) fixes.value - word.trim() else fixes.value + (word.trim() to say.trim())
    prefs.edit().putString("corrections", JSONObject(fixes.value).toString()).apply()
  }

  private fun loadFixes(): Map<String, String> {
    val o = JSONObject(prefs.getString("corrections", "{}")!!)
    return o.keys().asSequence().associateWith { o.getString(it) }
  }

  /** Copies the audio to Music/کتاب گویا, where any player finds it: one file, or one for each chapter. */
  fun export(b: Book, oneFile: Boolean) {
    val files = b.ready.indices.map { audio(b.id, it) }
    if (oneFile) {
      val whole = File(context.cacheDir, "whole.m4a")
      try {
        AudioFile.join(files, whole)
        publish(whole, fileName(b.title), b.title, b.title, "Music/کتاب گویا")
      } finally {
        whole.delete()
      }
    } else for ((i, c) in b.ready.withIndex()) {
      publish(files[i], "%03d - %s".format(java.util.Locale.ROOT, i + 1, fileName(c.title)), c.title, b.title, "Music/کتاب گویا/${fileName(b.title)}")
    }
  }

  /** Copies every chapter and the text to a folder of the book's own in Download/کتاب گویا. */
  fun exportAll(b: Book) {
    val folder = "Download/کتاب گویا/${fileName(b.title)}"
    for ((i, c) in b.ready.withIndex()) {
      publish(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, "%03d - %s.m4a".format(java.util.Locale.ROOT, i + 1, fileName(c.title)))
        put(MediaStore.Downloads.MIME_TYPE, "audio/mp4")
        put(MediaStore.Downloads.RELATIVE_PATH, folder)
      }) { out -> audio(b.id, i).inputStream().use { it.copyTo(out) } }
    }
    saveEpub(b, folder)
  }

  /** The book's chapters when all of its text is known, which for a PDF is only after its last page was read. */
  private fun chapters(b: Book): List<Chapter>? {
    val draft = Draft(File(textDir(b.id), "chapters.json"))
    return if (draft.complete) draft.chapters else if (b.kind == "txt") Chapters.of(TextFiles.txt(source(b).readBytes())) else null
  }

  /** Copies the book to a folder as an EPUB file, for reading apps. Null when its text was not read to the end yet. */
  fun saveEpub(b: Book, folder: String = "Download/کتاب گویا"): Uri? {
    val chapters = if (b.kind == "epub") emptyList() else chapters(b) ?: return null
    check(b.kind == "epub" || chapters.isNotEmpty()) { "در این کتاب متنی پیدا نشد." }
    return publish(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
      put(MediaStore.Downloads.DISPLAY_NAME, "${fileName(b.title)}.epub")
      put(MediaStore.Downloads.MIME_TYPE, EPUB)
      put(MediaStore.Downloads.RELATIVE_PATH, folder)
    }) { out ->
      if (b.kind == "epub") source(b).inputStream().use { it.copyTo(out) }
      else Epub.write(out, runCatching { UUID.fromString(b.id) }.getOrElse { UUID.nameUUIDFromBytes(b.id.toByteArray()) }.toString(), b.title, chapters, Covers.jacket(b.title))
    }
  }

  private fun fileName(t: String) = t.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trim('.').ifEmpty { "کتاب" }.take(60)

  private fun publish(file: File, name: String, title: String, album: String, folder: String) {
    publish(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
      put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.m4a")
      put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
      put(MediaStore.Audio.Media.TITLE, title)
      put(MediaStore.Audio.Media.ALBUM, album)
      put(MediaStore.Audio.Media.RELATIVE_PATH, folder)
    }) { out -> file.inputStream().use { it.copyTo(out) } }
  }

  /** Writes a file for other apps to see, which they do only when all of it is there. It takes the place of the copy we saved before under the same name. */
  private fun publish(where: Uri, values: ContentValues, write: (OutputStream) -> Unit): Uri {
    val resolver = context.contentResolver
    val name = values.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
    val before = resolver.query(where, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
      arrayOf(name, values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH) + "/"), null)?.use { c -> generateSequence { if (c.moveToNext()) c.getLong(0) else null }.toList() }.orEmpty()
    val uri = checkNotNull(resolver.insert(where, values.apply { put(MediaStore.MediaColumns.IS_PENDING, 1) })) { "not saved" }
    try {
      checkNotNull(resolver.openOutputStream(uri)).use(write)
      for (id in before) resolver.delete(ContentUris.withAppendedId(where, id), null, null)
      resolver.update(uri, ContentValues().apply {
        put(MediaStore.MediaColumns.IS_PENDING, 0)
        put(MediaStore.MediaColumns.DISPLAY_NAME, name) // while the old copy was there, ours was called "name (1)"
      }, null, null)
      return uri
    } catch (e: Exception) {
      resolver.delete(uri, null, null)
      throw e
    }
  }

  companion object {
    const val SAMPLE = "sample"
    const val NOT_PERSIAN = "این کتاب فارسی نیست. فعلاً فقط کتاب‌های فارسی را می‌خوانیم، ولی متنش آماده است."

    /** A book's title from the name of its file. */
    fun title(file: String) = file.substringBeforeLast('.').replace(Regex("[_\\-\\s]+"), " ").trim().ifEmpty { "کتاب" }.take(120)
    const val EPUB = "application/epub+zip"
  }

  private fun save(b: Book) {
    val file = File(dir(b.id), "book.json")
    val tmp = File(file.path + ".part")
    tmp.writeText(JSONObject().put("onBattery", b.onBattery).apply {
      put("title", b.title); put("kind", b.kind); put("stage", b.stage.name)
      put("progress", b.progress.toDouble()); put("error", b.error); put("textFirst", b.textFirst.name); put("from", b.from)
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
          file.parentFile!!.name, o.getString("title"), o.getString("kind"),
          Stage.entries.find { it.name == o.getString("stage") } ?: Stage.STOPPED, o.optBoolean("onBattery"), o.optDouble("progress", 0.0).toFloat(),
          List(c.length()) { c.getJSONObject(it).run { AudioChapter(getString("title"), getDouble("seconds"), getBoolean("ready")) } },
          o.optString("error"), TextFirst.entries.find { it.name == o.optString("textFirst") } ?: TextFirst.NO,
          o.optString("from"),
        )
      }.getOrNull()
    }
}
