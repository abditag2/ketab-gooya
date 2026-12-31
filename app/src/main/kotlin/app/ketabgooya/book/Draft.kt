package app.ketabgooya.book

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What has been read of a book so far, on disk, so that making it goes on from there and chapters never change. */
class Draft(private val file: File) {
  private val cutter = Chapters()
  private val list = mutableListOf<Chapter>()
  val chapters: List<Chapter> = list

  /** The chapters that are read aloud. */
  val spoken get() = list.filter(Chapter::persian)

  /** The first page whose text is not in here yet. */
  var nextPage = 0
    private set
  var complete = false
    private set

  /** Letters to be read aloud, also those of the chapter that is not complete. */
  val letters get() = spoken.sumOf(Chapter::letters) + cutter.size

  init {
    if (file.exists()) runCatching {
      val o = JSONObject(file.readText())
      val c = o.getJSONArray("chapters")
      for (i in 0 until c.length()) c.getJSONObject(i).let { list += Chapter(it.getString("title"), strings(it.getJSONArray("text"))) }
      nextPage = o.getInt("nextPage")
      complete = o.getBoolean("complete")
      cutter.title = o.getString("title")
      cutter.piece = o.getInt("piece")
      cutter.count = list.size
      cutter.inSources = o.optBoolean("inSources")
      cutter.body += strings(o.getJSONArray("text"))
    }.onFailure { list.clear(); cutter.body.clear(); cutter.title = ""; cutter.piece = 0; nextPage = 0; complete = false }
  }

  fun add(parts: List<Part>, nextPage: Int, last: Boolean) {
    for (p in Headings.mend(parts, cutter.title)) list += cutter.add(p)
    if (last) list += cutter.finish()
    this.nextPage = nextPage
    complete = last
    save()
  }

  private fun save() {
    file.parentFile!!.mkdirs()
    val part = File(file.path + ".part")
    part.writeText(
      JSONObject().put("nextPage", nextPage).put("complete", complete).put("title", cutter.title).put("piece", cutter.piece).put("inSources", cutter.inSources)
        .put("text", JSONArray(cutter.body))
        .put("chapters", JSONArray(list.map { JSONObject().put("title", it.title).put("text", JSONArray(it.paragraphs)) })).toString(),
    )
    check(part.renameTo(file))
  }

  private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
}
