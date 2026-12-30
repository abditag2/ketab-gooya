package app.ketabgooya

import app.ketabgooya.voice.Reading
import app.ketabgooya.voice.Saying
import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetSocketAddress

/** Nothing leaves without a "yes", and never what tells who somebody is or what they read. */
class OutboxTextTest {
  @get:Rule val folder = TemporaryFolder()

  private fun word(sentence: String, answer: Saying? = null) =
    RareWord("ژوزه", 3, sentence, listOf(Reading(listOf(13, 0, 10, 3), 0.6), Reading(listOf(14, 0, 8, 3), 0.4)), answer, written = "شماره‌ی من ۰۹۱۲۱۲۳۴۵۶۷")

  @Test fun nothingWithoutAYes() {
    val box = Outbox(folder.root)
    box.add(listOf("{}"))
    assertTrue(box.content.value.waiting.isEmpty())
    box.decide(false)
    box.add(listOf("{}"))
    assertTrue(box.batch().isEmpty())
    assertEquals(Consent.NO, Outbox(folder.root).content.value.consent)  // also after the app was closed
  }

  @Test fun offDeletesWhatWaits() {
    val box = Outbox(folder.root)
    box.decide(true)
    box.add(List(12) { "{\"n\":$it}" })
    assertEquals(5, box.batch().size)
    val gone = box.batch()
    box.sent(gone, 7)
    box.remove(box.content.value.waiting[0])
    assertEquals(6, box.content.value.waiting.size)
    box.decide(false)
    val after = Outbox(folder.root)
    assertTrue(after.content.value.waiting.isEmpty() && after.batch().isEmpty())
    assertEquals(gone.map { Sent(it, 7) }, after.content.value.sent)  // what is gone can still be seen
    after.decide(true)
    assertTrue(after.batch().isEmpty())
  }

  @Test fun onlyWhatWasPromised() {
    val item = JSONObject(Outbox.item(word("ژوزه از پله‌ها بالا رفت.", Saying("ژوزه", listOf(14, 0, 8, 3))), "شب‌های بلند", "1.2.3", 3)!!)
    assertEquals(setOf("word", "sentence", "readings", "choice", "written", "app", "model"), item.keys().asSequence().toSet())
    assertEquals(1, item.getInt("choice"))
    assertTrue(item.isNull("written"))
    val own = Outbox.item(word("ژوزه از پله‌ها بالا رفت.", Saying("خوزه", listOf(13, 0, 11, 3))), "شب‌های بلند", "1.2.3", 3)!!
    assertFalse("۰۹۱۲" in own)  // what was typed goes only as letters and signs
    assertTrue(JSONObject(own).isNull("choice"))
    assertEquals("خوزه", JSONObject(own).getJSONObject("written").getString("letters"))
    val none = JSONObject(Outbox.item(word("ژوزه از پله‌ها بالا رفت."), "شب‌های بلند", "1.2.3", 3)!!)
    assertTrue(none.isNull("choice") && none.isNull("written"))
  }

  @Test fun someSentencesStayAtHome() {
    fun fit(s: String) = Outbox.item(word(s), "شب‌های بلند", "1", 1)
    for (s in listOf(
      "ژوزه گفت شماره‌ام ۰۹۱۲ ۳۴۵ ۶۷ ۸۹ است.", "ژوزه: 0912-345-6789", "شناسنامه‌ی ژوزه ۱۲۳۴۵۶ بود.", "به ژوزه بنویسید: joze@example.org", "ژوزه در www.example.org نوشت.",
      "نشانی ژوزه example.com بود.", "ژوزه کتاب شبهای بلند را خواند.", "ژوزه " + "رفت ".repeat(60),
    )) assertNull(s, fit(s))
    assertNotNull(fit("ژوزه در سال ۱۳۵۷ دوازده سال داشت."))
  }

  @Test fun whatGoesOut() {
    val seen = mutableListOf<Pair<Map<String, List<String>>, String>>()
    var answer = 204
    val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    server.createContext("/") { x ->
      seen += x.requestHeaders.toMap() to x.requestBody.readBytes().decodeToString()
      x.sendResponseHeaders(answer, -1)
      x.close()
    }
    server.start()
    try {
      val batch = listOf("{\"word\":\"ژوزه\"}", "{\"word\":\"شیما\"}")
      Improve.post("http://localhost:${server.address.port}/words", batch)
      assertEquals("ژوزه", JSONArray(seen[0].second).getJSONObject(0).getString("word"))
      assertEquals(listOf("KetabGooya"), seen[0].first.entries.first { it.key.equals("user-agent", true) }.value)
      answer = 503
      assertTrue(runCatching { Improve.post("http://localhost:${server.address.port}/words", batch) }.exceptionOrNull() is IOException)
    } finally {
      server.stop(0)
    }
  }
}
