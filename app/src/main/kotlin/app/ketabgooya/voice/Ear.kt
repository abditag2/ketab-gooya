package app.ketabgooya.voice

import ai.onnxruntime.OnnxTensor
import app.ketabgooya.voice.Onnx.toFloats
import java.io.File
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hears whether a sentence was said as it is written. AvaSanj (Apache-2.0) writes down the single sounds of Persian speech; a word is wrong when another vowel, a missing or an extra
 * ezafe fits what it heard clearly better than what should be said.
 */
class Ear(file: File, threads: Int) : AutoCloseable {
  private val net = Onnx.session(file, threads)

  /** What is heard of [words] (see [Ear.words]) in [speech]. */
  fun hear(speech: FloatArray, words: List<String>): Heard {
    val x = even(slower(speech).let { if (it.size > MOST) it.copyOf(MOST) else it })
    val odds = Onnx.floats(x, 1, x.size.toLong()).use { t -> net.run(mapOf("sound" to t)).use { (it.get(0) as OnnxTensor).toFloats() } }
    return heard(Fit(odds), words)
  }

  /** The words said wrongly; how much is [wrong], 1 to 2 for each of them, less than 1 when there is none; and where every word was said (null: it has no sounds). */
  class Heard(val slips: List<Slip>, val wrong: Double, val places: List<Place?>)

  /** The word [at] was said wrongly. It needs so many frames [more] to be said rightly: an ezafe that was left out takes time. */
  class Slip(val at: Int, val more: Int)

  /** Frames of the voice, 40 ms each; the last is not part of it. */
  data class Place(val from: Int, val to: Int)

  override fun close() = net.close()

  /** How well letters fit what was heard: [heard] has the odds (as logarithms) of every sign, one step after the other. */
  internal class Fit(private val heard: FloatArray) {
    private val steps = heard.size / SIGNS.length
    private var base = IntArray(0)
    private var table = emptyList<DoubleArray>()

    /** From now on texts are measured that differ little from [text]: the table of its beginning is used again. Returns how badly it fits. */
    fun start(text: String): Double {
      base = letters(text)
      table = columns(base, 0)
      return end(table[table.size - 1], table.getOrNull(table.size - 2))
    }

    /** How badly [text] fits; the smaller the better. */
    fun cost(text: String): Double {
      val l = letters(text)
      var same = 0
      while (same < min(l.size, base.size) && l[same] == base[same]) same++
      val c = columns(l, same)
      return end(c[c.size - 1], c.getOrNull(c.size - 2))
    }

    /** Where each of [words] is said: from the last letter of the word before to the first of the next, at most 0.12 s from its own letters. */
    fun places(words: List<String>): List<Place?> {
      val l = letters(words.joinToString(" "))
      if (l.size >= steps) return words.map { null }
      // The likeliest way through the letters, step by step: how many places forward (0, 1 or 2) each of them came from.
      val states = 2 * l.size + 1
      val came = Array(steps) { ByteArray(states) }
      var now = DoubleArray(states) { if (it < 2) heard[if (it == 0) 0 else l[0]].toDouble() else NEVER }
      for (t in 1 until steps) now = DoubleArray(states) { s ->
        var best = now[s]
        if (s > 0 && now[s - 1] > best) { best = now[s - 1]; came[t][s] = 1 }
        if (s % 2 == 1 && s > 1 && l[s / 2] != l[s / 2 - 1] && now[s - 2] > best) { best = now[s - 2]; came[t][s] = 2 }
        best + heard[t * SIGNS.length + if (s % 2 == 0) 0 else l[s / 2]]
      }
      val first = IntArray(l.size)
      val end = IntArray(l.size)
      var s = if (states > 1 && now[states - 2] > now[states - 1]) states - 2 else states - 1
      for (t in steps - 1 downTo 0) {
        if (s % 2 == 1) {
          first[s / 2] = t
          if (end[s / 2] == 0) end[s / 2] = t + 1
        }
        s -= came[t][s]
      }
      var next = 0
      val own = words.map { w -> letters(w).size.let { n -> (next until next + n).also { next += n + 1 } } }
      val said = own.filter { !it.isEmpty() }
      return own.map { o ->
        val k = said.indexOf(o)
        if (k < 0) return@map null
        val a = max(first[o.first] - 6, if (k > 0) end[said[k - 1].last] else 0)
        val b = min(end[o.last] + 6, if (k < said.lastIndex) first[said[k + 1].first] else steps)
        Place(max(0.0, a / 2.0 - LATE).toInt(), ceil(b / 2.0 - LATE).toInt())
      }
    }

    private fun end(silence: DoubleArray, letter: DoubleArray?) = -plus(silence[steps - 1], letter?.get(steps - 1) ?: NEVER)

    /** The table of the CTC sum, a column for the silence before each letter, for each letter, and for the silence at the end. The first [same] letters are those of [base]. */
    private fun columns(l: IntArray, same: Int): List<DoubleArray> {
      val out = if (table.isEmpty()) ArrayList() else ArrayList(table.subList(0, 2 * same + 1))
      for (s in out.size..2 * l.size) {
        val sign = if (s % 2 == 0) 0 else l[s / 2]
        val before = out.getOrNull(s - 1)
        val skip = if (s % 2 == 1 && s > 1 && l[s / 2] != l[s / 2 - 1]) out[s - 2] else null
        val column = DoubleArray(steps)
        var last = NEVER
        for (t in 0 until steps) {
          var sum = if (t == 0) (if (s < 2) 0.0 else NEVER) else plus(last, before?.get(t - 1) ?: NEVER)
          if (t > 0 && skip != null) sum = plus(sum, skip[t - 1])
          last = sum + heard[t * SIGNS.length + sign]
          column[t] = last
        }
        out += column
      }
      return out
    }
  }

  internal companion object {
    private const val SIGNS = "_ ACQSZabcdefghijklmnopqrstuvxyz"  // as the network numbers them; the first is silence
    private const val VOWELS = "Aaeiou"
    private val TURNS = mapOf('a' to "eoA", 'e' to "aoAi", 'o' to "aeuA", 'A' to "a", 'i' to "e", 'u' to "o")  // what a vowel turns into when a word is said wrongly
    private val ALIKE = listOf("?i" to "yi", "?i" to "i", "?e" to "e", "ia" to "i?a", "iye" to "ie", "??" to "?", "oye" to "ove")
    private val TWICE = Regex("([^AaeiouE])\\1")
    private const val SURE = 1.0  // so much better must a wrong form fit
    private const val MOST = 60 * 16_000
    private const val EZAFE = 2  // frames
    private const val NEAR = 75  // frames
    private const val LATE = 0.44  // frames: a step of 20 ms hears a little more than its own time, and speech begins with KEPT samples of quiet
    private const val NEVER = -1e30

    /** The words of a text ([FrontEnd.clauses]) as the ear knows them: their sounds, and "-" before an ezafe. */
    fun words(clauses: List<String>): List<String> = clauses.flatMap { it.split(' ') }.map { w -> w.filter { it.isLetter() || it in "?-" } }.filter { w -> w.any { it.isLetter() } }

    private fun letters(text: String) = text.mapNotNull { c -> SIGNS.indexOf(c).takeIf { it > 0 } }.toIntArray()

    private fun plus(a: Double, b: Double): Double = if (a < b) plus(b, a) else if (a - b > 30) a else a + ln1p(exp(b - a))

    /** Ways to say the same word that nobody would call a mistake. */
    internal fun alike(w: String): Set<String> {
      val out = linkedSetOf(w, w.replace(TWICE, "$1"))
      for ((a, b) in ALIKE) out += out.filter { a in it.drop(1) }.map { it.replace(a, b) }
      out += out.filter { it.startsWith('?') }.map { it.drop(1) }
      return out + (if (w == "va") listOf("?o", "vo") else if (w == "?o") listOf("o") else emptyList())
    }

    /** Ways to say [w] wrongly, and the frames that the right way takes more. [ezafe]: it ends in one. */
    internal fun slips(w: String, ezafe: Boolean, last: Boolean): Map<String, Int> {
      val tail = if (!ezafe) "" else if (w.endsWith("ye") && w.length > 2 && w[w.length - 3] in VOWELS) "ye" else "e"
      val stem = w.dropLast(tail.length)
      val out = linkedMapOf<String, Int>()
      if (tail != "") out[stem] = EZAFE else if (!last && w !in setOf("?o", "vo", "o")) out[w + if (w.last() in VOWELS) "ye" else "e"] = -EZAFE
      for (k in stem.indices) for (v in TURNS[stem[k]].orEmpty()) out.putIfAbsent(stem.substring(0, k) + v + stem.substring(k + 1) + tail, 0)
      return out
    }

    internal fun heard(fit: Fit, words: List<String>): Heard {
      val said = words.map { it.replace("-", "") }.toMutableList()
      fun with(i: Int, form: String) = said.indices.joinToString(" ") { if (it == i) form else said[it] }
      repeat(2) {  // first the harmless ways to say each word, all words at once
        val now = fit.start(said.joinToString(" "))
        val best = words.mapIndexed { i, w -> (alike(w.replace("-", "")) - said[i]).map { it to fit.cost(with(i, it)) }.minByOrNull { it.second }?.takeIf { it.second < now - 0.05 }?.first }
        best.forEachIndexed { i, form -> if (form != null) said[i] = form }
      }
      val now = fit.start(said.joinToString(" "))
      val slips = mutableListOf<Slip>()
      var wrong = min(now / said.sumOf { it.length }.coerceAtLeast(1), 0.99)
      val heard = said.mapIndexed { i, w ->  // the words as they were said, the wrong ones too
        val worst = if (w.isEmpty()) null else slips(w, '-' in words[i], i == said.lastIndex).map { (form, more) -> Triple(form, more, now - fit.cost(with(i, form))) }.maxByOrNull { it.third }
        if (worst == null || worst.third <= SURE) return@mapIndexed w
        slips += Slip(i, worst.second)
        wrong += 1 + min(worst.third, 10.0) / 10
        worst.first
      }
      return Heard(slips, wrong, if (slips.isEmpty()) emptyList() else fit.places(heard))
    }

    /** The sounds [x] of [words] without the words that were [heard] wrong: [fill] gets a stretch with their places [empty] and the words in it, and gives it back full. */
    internal fun again(x: List<IntArray>, heard: Heard, words: List<String>, empty: Int, fill: (List<IntArray>, String) -> List<IntArray>): List<IntArray> {
      var out = x
      val places = heard.places.toMutableList()
      for (slip in heard.slips.sortedByDescending { it.at }) {  // from the end, so that the places before it stay right
        val place = places[slip.at] ?: continue
        val size = out[0].size
        val a = max(0, place.from - 1)
        val b = min(size, place.to + 1)
        if (a >= b) continue
        // The voice sees whole words up to three seconds around; or the whole sentence, when its written and its spoken words are not as many.
        val near = places.indices.filter { i -> i == slip.at || places[i]?.let { it.from >= a - NEAR && it.to <= b + NEAR } == true }
        val (l, r) = near.first() to near.last()
        val part = words.size == places.size && places[l]!!.from <= a && places[r]!!.to >= b - 2
        val from = if (!part || l == 0) 0 else places[l]!!.from
        val to = if (!part || r == words.lastIndex) size else max(b, places[r]!!.to)
        val long = max(3, b - a + slip.more)
        val full = fill(out.map { it.copyOfRange(from, a) + IntArray(long) { empty } + it.copyOfRange(b, to) }, (if (part) words.subList(l, r + 1) else words).joinToString(" "))
        out = out.mapIndexed { i, o -> o.copyOfRange(0, from) + full[i] + o.copyOfRange(to, size) }
        val late = long - (b - a)
        for (i in slip.at + 1..places.lastIndex) places[i] = places[i]?.let { Place(it.from + late, it.to + late) }
      }
      return out
    }

    /** From 24,000 samples a second to 16,000. */
    internal fun slower(x: FloatArray): FloatArray = FloatArray((2 * x.size + 2) / 3) { n ->
      val from = n / 2 * 3 - 10
      var sum = 0.0
      for (k in BLEND[n % 2].indices) if (from + k in x.indices) sum += x[from + k] * BLEND[n % 2][k]
      sum.toFloat()
    }

    private val BLEND = Array(2) { j ->
      DoubleArray(23) { k ->
        val t = ((k - 10) / 3.0 - j / 2.0) * 1.98
        if (t <= -6 || t >= 6) 0.0 else cos(t * PI / 12).let { it * it } * (if (t == 0.0) 1.0 else sin(t * PI) / (t * PI)) * 0.66
      }
    }

    /** The sound as the network was taught to hear it: around 0, always as loud. */
    private fun even(x: FloatArray): FloatArray {
      val mean = x.average()
      val spread = sqrt(x.sumOf { (it - mean) * (it - mean) } / (x.size - 1).coerceAtLeast(1)) + 1e-7
      return FloatArray(x.size) { ((x[it] - mean) / spread).toFloat() }
    }
  }
}
