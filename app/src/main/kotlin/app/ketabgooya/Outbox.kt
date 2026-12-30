package app.ketabgooya

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Whether the person lets the app send the words they answered. The question is put once; until then, and after "no", nothing is kept for sending. */
enum class Consent { UNASKED, NO, YES }

/** What was sent, as it was sent, and when. */
data class Sent(val text: String, val at: Long)

/** The words that wait to be sent, and those that were. Every one is kept as the text that goes out, so that people see just that. */
class Outbox(private val dir: File) {
  data class Content(val consent: Consent, val waiting: List<String>, val sent: List<Sent>)

  private val file = File(dir, "words.json")
  private val state = MutableStateFlow(load())
  val content: StateFlow<Content> = state

  private fun load(): Content = runCatching {
    val o = JSONObject(file.readText())
    val sent = o.getJSONArray("sent")
    Content(Consent.valueOf(o.getString("consent")), strings(o.getJSONArray("waiting")), List(sent.length()) { sent.getJSONObject(it).run { Sent(getString("text"), getLong("at")) } })
  }.getOrDefault(Content(Consent.UNASKED, emptyList(), emptyList()))

  private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

  private fun change(change: (Content) -> Content) = synchronized(this) {
    val new = change(state.value)
    dir.mkdirs()
    val part = File(file.path + ".part")
    part.writeText(
      JSONObject().put("consent", new.consent.name).put("waiting", JSONArray(new.waiting))
        .put("sent", JSONArray(new.sent.map { JSONObject().put("text", it.text).put("at", it.at) })).toString(),
    )
    check(part.renameTo(file))
    state.value = new
  }

  /** "No" also deletes what waits. */
  fun decide(yes: Boolean) = change { if (yes) it.copy(consent = Consent.YES) else it.copy(consent = Consent.NO, waiting = emptyList()) }

  fun add(items: List<String>) = change { if (it.consent == Consent.YES) it.copy(waiting = it.waiting + items) else it }
  fun remove(item: String) = change { it.copy(waiting = it.waiting - item) }
  fun removeAll() = change { it.copy(waiting = emptyList()) }

  /** A few words by chance, so that neither their order nor their company tells which book they are from. Nothing without a "yes". */
  fun batch(): List<String> = state.value.let { if (it.consent == Consent.YES) it.waiting.shuffled().take(BATCH) else emptyList() }

  fun sent(batch: List<String>, at: Long) = change { it.copy(waiting = it.waiting - batch.toSet(), sent = it.sent + batch.map { text -> Sent(text, at) }) }

  companion object {
    const val BATCH = 5
    private const val LONGEST = 210  // letters of a sentence, with the dots where it was cut

    /** What is sent about one word; null when its sentence is better kept at home. */
    fun item(w: RareWord, title: String, app: String, model: Int): String? {
      if (!fit(w.sentence, title)) return null
      val own = w.answer?.takeIf { w.choice == null }
      return JSONObject().put("word", w.word).put("sentence", w.sentence)
        .put("readings", JSONArray(w.readings.map { reading(w.word, it.signs) }))
        .put("choice", w.choice ?: JSONObject.NULL).put("written", own?.let { reading(it.text, it.signs.orEmpty()) } ?: JSONObject.NULL)
        .put("app", app).put("model", model).toString()
    }

    private fun reading(word: String, signs: List<Int>) = JSONObject().put("text", app.ketabgooya.voice.Readings.shown(word, signs)).put("letters", word).put("signs", JSONArray(signs))

    private val NUMBER = Regex("(\\p{Nd}[\\s\\p{P}\\u200c+]*){5}")  // of a phone, a person, an account
    private val ADDRESS = Regex("@|www|https?:|[\\w-]\\.[a-z]{2,}", RegexOption.IGNORE_CASE)

    fun fit(sentence: String, title: String) = sentence.length <= LONGEST && !NUMBER.containsMatchIn(sentence) && !ADDRESS.containsMatchIn(sentence) &&
      !(title.length > 3 && plain(title) in plain(sentence))

    private fun plain(s: String) = s.filter { it.isLetterOrDigit() }.replace('ي', 'ی').replace('ك', 'ک')
  }
}
