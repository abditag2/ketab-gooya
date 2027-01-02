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
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hears whether a sentence was said as it is written. AvaSanj (Apache-2.0) writes down the single sounds of Persian speech; a word is wrong when another vowel, a missing or an extra
 * ezafe fits what it heard clearly better than what should be said. And it hears where the voice stops in the middle of what belongs together.
 */
class Ear(file: File, threads: Int) : AutoCloseable {
  private val net = Onnx.session(file, threads, keep = false)

  /** What is heard of [words] (see [Ear.words]) in [speech]. Only the words [at] are asked whether they were said rightly. */
  fun hear(speech: FloatArray, words: List<String>, at: IntRange = words.indices): Heard {
    val x = even(slower(speech).let { if (it.size > MOST) it.copyOf(MOST) else it })
    val odds = Onnx.floats(x, 1, x.size.toLong()).use { t -> net.run(mapOf("sound" to t)).use { (it.get(0) as OnnxTensor).toFloats() } }
    return heard(Fit(odds), words, at)
  }

  /** The words said wrongly, and where every word was said (null: it has no sounds). */
  class Heard(val slips: List<Slip>, val places: List<Place?>)

  /**
   * The word [at] was said wrongly, and how clearly so: [bad] is 1 to 2. It needs so many frames [more] to be said rightly: an ezafe that was left out takes time.
   * With a [joint]: there is a pause after the word where nobody would make one; the joint, and no more, is to be said again.
   */
  class Slip(val at: Int, val more: Int, val bad: Double, val joint: Place? = null)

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

    /** The steps in which the letters of each of [words] are heard; null: it has none. */
    fun spans(words: List<String>): List<IntRange?> {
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
      return own.map { if (it.isEmpty()) null else first[it.first] until end[it.last] }
    }

    /** Where the words with these [spans] are said: from the last letter of the word before to the first of the next, at most 0.12 s from its own letters. */
    fun places(spans: List<IntRange?>): List<Place?> {
      val said = spans.filterNotNull()
      return spans.map { l ->
        val k = said.indexOf(l ?: return@map null)
        val a = max(l.first - 6, if (k > 0) said[k - 1].last + 1 else 0)
        val b = min(l.last + 7, if (k < said.lastIndex) said[k + 1].first else steps)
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
    private val TURNS = mapOf('a' to "eoA", 'e' to "aoAi", 'o' to "aeuA", 'A' to "ai", 'i' to "e", 'u' to "o")  // what a vowel turns into when a word is said wrongly
    private val ALIKE = listOf("?i" to "yi", "?i" to "i", "?e" to "e", "ia" to "i?a", "iye" to "ie", "??" to "?", "oye" to "ove")
    private val TWICE = Regex("([^AaeiouE])\\1")
    private const val SURE = 1.0  // so much better must a wrong form fit
    private const val MOST = 60 * 16_000
    private const val EZAFE = 2  // frames
    private const val TIMES = 2  // so often a word is said again: what is still wrong then is nearly always the ear's own mistake, or what the reader wrote
    private const val SEEN = 75  // frames around it that the voice sees
    private const val HEARD = 38  // and that are heard: each time the whole sentence would take three times as long
    private const val STOP = 10  // steps of 20 ms from the last letter of a word to the first of the next: 4 are usual, and so many were called a pause when [Breath] was taught
    private const val JOINT = 2  // frames on each side of a pause that are said again, and as many are left between the two words
    private const val LATE = 0.44  // frames: a step of 20 ms hears a little more than its own time, and speech begins with a moment of quiet
    private const val NEVER = -1e30

    /** The words of a text ([FrontEnd.clauses]) as the ear knows them: their sounds, "-" before an ezafe, and [FrontEnd.TOGETHER] at the end if the next word belongs to it. */
    fun words(clauses: List<String>): List<String> = clauses.flatMap { it.split(' ') }.map { w -> w.filter { it.isLetter() || it in KEPT } }.filter { w -> w.any { it.isLetter() } }

    private const val KEPT = "?-${FrontEnd.TOGETHER}"

    private fun sounds(word: String) = word.filter { it.isLetter() || it == '?' }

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

    internal fun heard(fit: Fit, words: List<String>, at: IntRange = words.indices): Heard {
      val said = words.map(::sounds).toMutableList()
      fun with(i: Int, form: String) = said.indices.joinToString(" ") { if (it == i) form else said[it] }
      repeat(2) {  // first the harmless ways to say each word, all words at once
        val now = fit.start(said.joinToString(" "))
        val best = words.mapIndexed { i, w -> (alike(sounds(w)) - said[i]).map { it to fit.cost(with(i, it)) }.minByOrNull { it.second }?.takeIf { it.second < now - 0.05 }?.first }
        best.forEachIndexed { i, form -> if (form != null) said[i] = form }
      }
      val now = fit.start(said.joinToString(" "))
      val slips = mutableListOf<Slip>()
      val heard = said.mapIndexed { i, w ->  // the words as they were said, the wrong ones too
        val worst = if (w.isEmpty() || i !in at) null else slips(w, '-' in words[i], i == said.lastIndex).map { (form, more) -> Triple(form, more, now - fit.cost(with(i, form))) }.maxByOrNull { it.third }
        if (worst == null || worst.third <= SURE) return@mapIndexed w
        slips += Slip(i, worst.second, 1 + min(worst.third, 10.0) / 10)
        worst.first
      }
      if (slips.isEmpty() && words.none { it.last() == FrontEnd.TOGETHER }) return Heard(slips, emptyList())
      val spans = fit.spans(heard)
      for (i in at) if (words[i].last() == FrontEnd.TOGETHER) {
        val end = (spans[i] ?: continue).last + 1
        val next = (spans.getOrNull(i + 1) ?: continue).first
        if (next - end < STOP) continue
        val joint = Place((end / 2.0 - LATE).roundToInt() - JOINT, (next / 2.0 - LATE).roundToInt() + JOINT)
        slips += Slip(i, 3 * JOINT - (joint.to - joint.from), 1.0, joint)
      }
      return Heard(slips, if (slips.isEmpty()) emptyList() else fit.places(spans))
    }

    /**
     * [take] with the [words] that were [heard] wrong and the wrong pauses between them said again, one after the other. [fill] gets a stretch of the sounds with places [empty] and the words in it as they are [written], and
     * gives it back full. Only what changes is turned into sound ([speech]: the frames from, until), and only the words close to it are heard. What is not better than before is not kept.
     */
    internal fun mended(take: Take, heard: Heard, words: List<String>, written: List<String>, empty: Int, fill: (List<IntArray>, String) -> List<IntArray>,
                        speech: (List<IntArray>, Int, Int) -> FloatArray, hear: (FloatArray, List<String>, IntRange) -> Heard): Take {
      var best = take
      val places = heard.places.toMutableList()
      val bad = DoubleArray(words.size).also { b -> heard.slips.forEach { b[it.at] += it.bad } }
      for (slip in heard.slips.sortedBy { it.at }.reversed()) {  // from the end, so that the places before it stay right
        val place = slip.joint ?: places[slip.at]?.let { Place(it.from - 1, it.to + 1) } ?: continue
        val its = slip.at..(if (slip.joint == null) slip.at else slip.at + 1)
        val old = best
        val size = old.sounds[0].size
        val a = max(0, place.from)
        val b = min(size, place.to)
        if (a >= b) continue
        val long = max(3, b - a + slip.more)
        val late = long - (b - a)
        // Whole words up to so many frames around it; the whole sentence if it has none.
        fun around(far: Int): IntRange {
          val i = places.indices.filter { i -> i in its || places[i]?.let { it.from >= a - far && it.to <= b + far } == true }
          return if (places[i.first()]!!.from <= a && places[i.last()]!!.to >= b - 2) i.first()..i.last() else places.indices
        }
        fun from(w: IntRange) = if (w.first == 0) 0 else places[w.first]!!.from
        fun to(w: IntRange) = if (w.last == places.lastIndex) size else max(b, places[w.last]!!.to)
        val seen = if (written.size == places.size) around(SEEN) else places.indices
        val near = around(HEARD)
        val close = max(its.first - 1, near.first)..min(its.last + 1, near.last)
        val (l, r) = max(0, a - Take.WIDE) to min(size, b + Take.WIDE)
        for (time in 1..TIMES) {
          val full = fill(old.sounds.map { it.copyOfRange(from(seen), a) + IntArray(long) { empty } + it.copyOfRange(b, to(seen)) }, (if (seen == places.indices) written else written.slice(seen)).joinToString(" "))
          val sounds = old.sounds.mapIndexed { i, o -> o.copyOfRange(0, from(seen)) + full[i] + o.copyOfRange(to(seen), size) }
          val next = Take(sounds, old.speech.copyOf(if (l == 0) 0 else Take.start(l)) + speech(sounds, l, r + late) + old.speech.copyOfRange(Take.start(r), old.speech.size))
          val now = hear(next.speech.copyOfRange(if (near.first == 0) 0 else Take.start(from(near)), Take.start(to(near) + late)), words.slice(near), close.first - near.first..close.last - near.first)
          val wrong = DoubleArray(words.size).also { w -> now.slips.forEach { w[it.at + near.first] += it.bad } }
          if (close.sumOf { wrong[it] } < close.sumOf { bad[it] }) {
            best = next
            close.forEach { bad[it] = wrong[it] }
          }
          if (wrong[slip.at] == 0.0) break
        }
        if (best !== old) for (i in slip.at + 1..places.lastIndex) places[i] = places[i]?.let { Place(it.from + late, it.to + late) }
      }
      return best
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
