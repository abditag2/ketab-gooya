package app.ketabgooya.voice

import ai.onnxruntime.OnnxTensor
import app.ketabgooya.voice.Onnx.tensor
import app.ketabgooya.voice.Onnx.toFloats
import java.io.File

/**
 * Where a person pauses while reading aloud. Half of these places have no mark in the print, and a voice that runs over them, or stops somewhere else, is hard to follow. A small network
 * (ketab-voice, `breath.py`) looks at what the [Reader] understood of the text. It was taught by the narrators of 640 hours of audiobooks.
 */
class Breath(file: File, threads: Int) : AutoCloseable {
  private val net = Onnx.session(file, threads)

  private class Word(val end: Int, val bare: String, val mark: Int)

  /** The chance of a pause at the end of every word of [text], by its place. [reader] gives what the network of the [Reader] has for a text under a name. */
  fun pauses(text: String, reader: (String, String, (OnnxTensor) -> Map<Int, Double>) -> Map<Int, Double>): Map<Int, Double> {
    val words = WORD.findAll(text).mapNotNull { m ->
      val bare = MARKS.replace(m.value, "")
      val marks = END.find(m.value)?.value.orEmpty()
      val mark = if (marks.any { it in STOPS }) STOP else if (marks.isEmpty()) 0 else maxOf(1, KINDS.indexOf(marks[0]))
      if (bare.isEmpty()) null else Word(m.range.first + m.value.trimEnd { it in CLOSING }.length, bare, mark)
    }.toList()
    if (words.isEmpty()) return emptyMap()
    // The audiobooks' texts have no marks but full stops, so the network never saw others; what a comma tells beside it is weighed in at its end.
    val asked = StringBuilder()
    val ends = LongArray(words.size)
    val since = FloatArray(words.size)
    words.forEachIndexed { i, w ->
      if (i > 0) asked.append(' ')
      asked.append(w.bare)
      ends[i] = asked.length - 1L
      if (w.mark == STOP) asked.append('.')
      since[i] = minOf(20f, if (i == 0 || words[i - 1].mark != 0) 1f else since[i - 1] + 1)
    }
    return reader(asked.toString(), "vectors") { vectors ->
      val n = words.size.toLong()
      Onnx.longs(ends, 1, n).use { e ->
        Onnx.longs(LongArray(words.size) { words[it].mark.toLong() }, 1, n).use { m ->
          Onnx.floats(since, 1, n).use { s ->
            net.run(mapOf("vectors" to vectors, "end" to e, "mark" to m, "since" to s)).use { r ->
              val chance = r.tensor("chance").toFloats()
              words.indices.associate { words[it].end to if (words[it].mark == STOP) 1.0 else chance[it].toDouble() }
            }
          }
        }
      }
    }
  }

  override fun close() = net.close()

  companion object {
    const val SURE = 0.5  // where so many people pause, it is written into the text
    const val NEVER = 0.1  // and where so few do, the voice must not
    private const val STOP = 9  // the end of a sentence
    private const val KINDS = " ،؛:"
    private const val STOPS = ".!؟?…"
    private const val CLOSING = " .،؛:!؟…«»()-"
    private val WORD = Regex("\\S+")
    private val MARKS = Regex("[،؛:«»\"()\\[\\]…\\-–—.!؟?٬]+")
    private val END = Regex("[،؛:.!؟?…]+[»\")]*$")
  }
}
