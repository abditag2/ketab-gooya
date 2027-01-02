package app.ketabgooya.book

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.OnnxTensor
import java.io.File
import java.nio.LongBuffer
import java.text.Normalizer

/**
 * Where one word ends and the next begins. Old books leave hardly any room between the words; the page reader gets every letter and loses the gap: «صدخاکی», «درسال», «یک‌طرف‌و».
 * A small network (ketab-voice, `gaps.py`) looks at the letters and at the gaps as they were read, and says what belongs after each letter. It learned this from clean text whose gaps had been spoiled
 * on purpose. It knows one more thing: what old books print as one word with the next (بشاه) is «به شاه».
 */
class Gaps(file: File, threads: Int) : AutoCloseable {
  private val env = OrtEnvironment.getEnvironment()
  private val net = OrtSession.SessionOptions().use { o ->
    o.setIntraOpNumThreads(threads)
    env.createSession(file.path, o)
  }
  private val ids: Map<Char, Int> = net.metadata.customMetadata.getValue("abc").withIndex().associate { (i, c) -> c to i }

  /** The letters and signs of a text: what each is, what stands after it, and where it begins. */
  private class Print(val kind: IntArray, val gap: IntArray, val at: IntArray)

  private fun print(text: String): Print {
    val kind = ArrayList<Int>()
    val gap = ArrayList<Int>()
    val at = ArrayList<Int>()
    for ((i, c) in text.withIndex()) {
      if (c == '\u0654' && kind.lastOrNull() == ids['ه']) kind[kind.lastIndex] = ids.getValue('ۀ')
      if (c in MARKS || c in UNSEEN) continue
      if (c == ' ' || c == '\u00a0') { if (gap.isNotEmpty()) gap[gap.lastIndex] = SPACE } else if (c == HALF || c == '\u00ac') { if (gap.lastOrNull() == NONE) gap[gap.lastIndex] = HALVED } else {
        kind += ids[FOLD[c] ?: c] ?: ids.getValue(if (c.isDigit()) '0' else if (c.isLetter()) 'a' else '*')
        gap += NONE
        at += i
      }
    }
    return Print(kind.toIntArray(), gap.toIntArray(), at.toIntArray())
  }

  fun mend(p: Part): Part = if (p is Part.Title) Part.Title(mend(p.text)) else Part.Paragraph(mend(p.text))

  /** [text] with the gaps between its words put right. */
  fun mend(text: String): String {
    val t = Normalizer.normalize(text, Normalizer.Form.NFC)
    val p = print(t)
    val n = p.kind.size
    if (n < 2) return text
    val best = p.gap.copyOf()
    var from = 0
    while (true) {
      val to = minOf(n, from + WIDTH)
      val skip = if (from == 0) 0 else LAP / 2
      look(p, from, to) { k, chances ->
        val i = from + k
        if (k >= skip && i + 1 < n && open(p.kind[i], p.kind[i + 1])) {
          val b = chances.indices.maxBy { chances[it] }
          val number = (p.kind[i] == FIGURE) != (p.kind[i + 1] == FIGURE)  // a word never runs into a number
          best[i] = if (chances[b] >= SURE && !(number && b < p.gap[i])) b else p.gap[i]
        }
      }
      if (to == n) break
      from = to - LAP
    }
    return buildString {
      append(t, 0, p.at[0])
      for (i in 0 until n) {
        val piece = t.substring(p.at[i], if (i + 1 < n) p.at[i + 1] else t.length)
        if (best[i] == p.gap[i]) append(piece) else append(piece.filter { it != ' ' && it != HALF && it != '\u00a0' && it != '\u00ac' }).append(WRITTEN[best[i]])
      }
    }
  }

  private fun look(p: Print, from: Int, to: Int, each: (Int, FloatArray) -> Unit) {
    val n = (to - from).toLong()
    fun tensor(a: IntArray) = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(to - from) { a[from + it].toLong() }), longArrayOf(1, n))
    tensor(p.kind).use { letters -> tensor(p.gap).use { gaps -> net.run(mapOf("letters" to letters, "gaps" to gaps)).use { r ->
      val b = (r.get("chances").get() as OnnxTensor).floatBuffer
      val c = FloatArray(WRITTEN.size)
      for (k in 0 until to - from) {
        b.get(c)
        each(k, c)
      }
    } } }
  }

  private val LETTERS = ids.filterKeys { it.isLetter() || it == '0' }.values.toSet()
  private val FIGURE = ids.getValue('0')
  private val LATIN = ids.getValue('a')

  /** Whether the gap between two letters may change: not inside numbers and English, of which the network sees only that they are there. */
  private fun open(a: Int, b: Int) = a in LETTERS && b in LETTERS && !(a == b && (a == FIGURE || a == LATIN))

  override fun close() = net.close()

  companion object {
    /** A book that came as text: old ones are typed as they were printed («باو», «میشد»), and in some PDFs turned into text words run together. [models] may lack the network. */
    fun mend(parts: List<Part>, models: File): List<Part> {
      val file = File(models, "gaps.onnx")
      return if (file.exists()) Gaps(file, 2).use { g -> parts.map(g::mend) } else parts
    }

    private const val HALF = '\u200c'
    private const val NONE = 0
    private const val HALVED = 1
    private const val SPACE = 2
    private val WRITTEN = listOf("", "\u200c", " ", "ه ")
    private const val WIDTH = 512
    private const val LAP = 96
    private const val SURE = 0.5f
    private val MARKS = '\u064b'..'\u065f'
    private const val UNSEEN = "\u0670\u0640\u200b\u200d\u200e\u200f\u202a\u202b\u202c\u202d\u202e\ufeff"
    private val FOLD = mapOf('ي' to 'ی', 'ى' to 'ی', 'ك' to 'ک', '?' to '؟', ',' to '،', ';' to '؛', '–' to '-', '—' to '-', '“' to '«', '”' to '»', '"' to '«', '[' to '(', ']' to ')')
  }
}
