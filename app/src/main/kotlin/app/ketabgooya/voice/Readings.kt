package app.ketabgooya.voice

import kotlin.math.exp
import kotlin.math.ln

/** What is to be said for a printed word: [text] in its place, and how: a sign for each letter ([Reader]), [Readings.OPEN] where the reader decides. */
data class Saying(val text: String, val signs: List<Int>? = null)

/** One way to say a word, and how likely it is among all. */
data class Reading(val signs: List<Int>, val share: Double)

/** The ways a word can be said, worked out from the odds of its letters (ketab-voice: `narrators.py`, `doubt.py`, `key.py`), and written for people with their vowels. */
object Readings {
  const val OPEN = 255
  private const val LISTED = 0.7  // how sure a list is that the reader does not agree with

  // the vowels of a sign, and what is added to them when the letter itself is said, or said twice
  private const val LONG_A = 1
  private const val A = 2
  private const val E = 3
  private const val I = 4
  private const val O = 5
  private const val U = 6
  private const val YE = 7
  private const val SAID = 8
  private const val TWICE = 16

  private const val FATHA = '\u064e'
  private const val KASRA = '\u0650'
  private const val DAMMA = '\u064f'
  private const val SHADDA = '\u0651'
  private const val SUKUN = '\u0652'
  private const val TANVIN = '\u064b'
  private const val SMALL_ALEF = '\u0670'
  private const val MARKS = "$FATHA$KASRA$DAMMA$SHADDA$SUKUN$TANVIN$SMALL_ALEF"
  private const val HALF = '\u200c'
  private val fold = mapOf('ي' to 'ی', 'ى' to 'ی', 'ك' to 'ک', 'ۀ' to 'ه', 'ة' to 'ه', 'إ' to 'ا')

  /** Only the letters of a word, always written the same way: the name under which it is known. */
  fun letters(word: String) = buildString { for (c in word) (fold[c] ?: c).let { if (it in Reader.SOUNDS) append(it) } }

  /** The sign of a last letter without the ezafe, which belongs to the sentence and not to the word. */
  fun bare(letter: Char, sign: Int): Int = when {
    sign == OPEN -> OPEN
    sign < SAID && sign == YE -> when (letter) { 'ه' -> E; 'و' -> O; 'ی' -> I; else -> LONG_A }
    sign >= SAID && (sign % 8 == E || sign % 8 == YE) -> sign - sign % 8
    else -> sign
  }

  /** The same with the ezafe, or null when there can be none. */
  private fun ezafe(sign: Int): Int? = if (sign >= SAID && sign % 8 == 0) sign + E else if (sign in listOf(LONG_A, E, O, I)) YE else null

  /** The odds of the word's letters at one place, without the ezafe. [joined]: an ending follows after a half space, and the last vowel is a part of it. */
  fun bare(word: String, odds: List<DoubleArray>, joined: Boolean): List<DoubleArray> {
    val out = odds.mapIndexed { k, p ->
      if (k < odds.lastIndex) p.copyOf() else DoubleArray(p.size).also { sum ->
        p.forEachIndexed { s, x -> sum[bare(word[k], s).let { if (joined && it >= SAID) it - it % 8 else it }] += x }
      }
    }
    // mAri-ye: before an ezafe the last ی is a y, and its i stands with the letter before it. Without the ezafe the ی is the i
    if (word.length > 1 && word.last() == 'ی') {
      val (before, last) = out.takeLast(2)
      if (before.indices.maxBy { before[it] } % 8 == I && last.indices.maxBy { last[it] } == SAID) {
        for (s in before.indices) if (s % 8 == I) { before[s - I] += before[s]; before[s] = 0.0 }
        last[I] += last[SAID]
        last[SAID] = 0.0
      }
    }
    return out
  }

  /** The likely ways to say [word], the likeliest first, from the average odds of its letters. One alone: the reader is sure. */
  fun likely(word: String, odds: List<DoubleArray>): List<Reading> {
    var beam = listOf(0.0 to emptyList<Int>())
    for (p in odds) {
      val top = p.indices.filter { p[it] > 0.001 }.sortedByDescending { p[it] }.take(4)
      beam = beam.flatMap { (sum, s) -> top.map { sum + ln(p[it]) to s + it } }.sortedByDescending { it.first }.take(48)
    }
    // what sounds the same is one way
    val ways = LinkedHashMap<String, Reading>()
    for ((sum, s) in beam.take(12)) alike(word, s).let { ways[it] = Reading(ways[it]?.signs ?: s, (ways[it]?.share ?: 0.0) + exp(sum)) }
    val all = ways.values.sumOf { it.share }
    val sorted = ways.values.filter { once(it.signs) }.ifEmpty { ways.values }.sortedByDescending { it.share }.map { it.copy(share = it.share / all) }
    return (sorted.take(1) + sorted.drop(1).filter { it.share > 0.02 && spelled(word, it.signs) }).distinctBy { shown(word, it.signs) }.take(4)
  }

  /**
   * The [likely] ways to say a word together with those that the lists have ([listed]). If the reader's first choice is in the lists, that is sure. If not,
   * the lists come first, but nobody can be sure: dictionaries have mistakes too.
   */
  fun checked(word: String, likely: List<Reading>, listed: List<List<Int>>): List<Reading> {
    if (listed.isEmpty()) return likely
    val names = listed.map { alike(word, it) }
    if (alike(word, likely[0].signs) in names) return listOf(Reading(likely[0].signs, 1.0))
    val first = listed.zip(names).distinctBy { it.second }.map { (s, name) -> Reading(s, likely.find { alike(word, it.signs) == name }?.share ?: 0.0) }.sortedByDescending { it.share }
    val all = (first + likely.filter { alike(word, it.signs) !in names }).distinctBy { shown(word, it.signs) }.take(4)
    val rest = all.drop(1).sumOf { it.share + 0.01 }
    return listOf(all[0].copy(share = LISTED)) + all.drop(1).map { it.copy(share = (1 - LISTED) * (it.share + 0.01) / rest) }
  }

  private fun sounds(word: String, signs: List<Int>) = word.indices.joinToString("") { (if (signs[it] >= SAID) Reader.SOUNDS.getValue(word[it]).toString() else "") + Reader.VOWELS[signs[it] % 8] }

  private val glide = Regex("i?y(?=[Aaeiou])|i(?=[Aaeou])")
  private val double = Regex("(.)\\1")
  private fun alike(word: String, signs: List<Int>) =
    glide.replace(sounds(word, signs).replace("?", "").replace("ow", "o").replace("ei", "ey"), "i").replace(double, "$1") + signs.joinToString("") { if (it >= TWICE) "2" else "1" }

  private val lastYe = Regex("(i(ye?)?|iye|y)$")

  /** Whether no vowel comes twice, with a letter and with the silent ه or و after it. */
  private fun once(signs: List<Int>) = (1 until signs.size).none { signs[it] in 1 until SAID && signs[it - 1] % 8 != 0 }

  /** Could this be written so? An alef inside a word is a long A, or silent after خو, and a last ی is an i. */
  private fun spelled(word: String, signs: List<Int>): Boolean {
    for (k in 1 until word.length) if (word[k] == 'ا') {
      val v = signs[k] % 8
      if (v != LONG_A && v != 0 || signs[k] == 0 && word[k - 1] !in "وخ") return false
    }
    if (word.indices.any { signs[it] % 8 == LONG_A && word[it] !in "اآأویلمحهس" && word.getOrNull(it + 1) !in listOf('ا', 'آ') }) return false
    return word.length < 3 || word.last() != 'ی' || word[word.length - 2] in "او" || lastYe.containsMatchIn(sounds(word, signs))
  }

  /**
   * The word with its vowels, as people write how a word is said: بَنّا، ژُزِف. A و that is said as a short o is left out, as dictionaries do, for
   * else nobody could tell it from a long u; a و or ی that is a consonant has the sign for "no vowel".
   */
  fun shown(word: String, signs: List<Int>): String = buildString {
    word.forEachIndexed { k, c ->
      val s = signs[k]
      val v = s % 8
      val next = word.getOrNull(k + 1)
      val mark = when (v) { A -> FATHA; E -> KASRA; O -> DAMMA; else -> null }
      if (s == OPEN) append(c)
      else if (s < SAID && mark != null && k > 0 && c in "وه") {  // the vowel is that of the letter before
        append(mark)
        if (c == 'ه') append(c)
      } else {
        append(c)
        if (s >= TWICE) append(SHADDA)
        when {
          v == A && c == 'ا' && k > 0 && next == null -> append(TANVIN)
          mark != null -> append(mark)
          v == LONG_A -> if (c !in "اآأ" && next != 'ا' && next != 'آ') append(SMALL_ALEF)
          v == I -> if (c != 'ی' && next != 'ی') append(KASRA)
          v == U -> if (c != 'و' && next != 'و') append(DAMMA)
          s == SAID && c in "وی" && k > 0 && word[k - 1] !in "اآ" && next != null && next !in "اآ" -> append(SUKUN)
        }
      }
    }
  }

  /**
   * What a person wrote for [word]: with vowel signs, or in other letters as it is heard, or both. Letters without a sign stay open, unless one of the
   * [offered] readings fits all that was written. Null when it says nothing new.
   */
  fun written(word: String, text: String, offered: List<Reading> = emptyList()): Saying? {
    val say = StringBuilder()
    val signs = mutableListOf<Int>()
    var marks = ""  // of the letter being read
    for (c in "${text.trim()} ") {
      if (c in MARKS) { marks += c; continue }
      if (marks.isNotEmpty() && say.isNotEmpty()) signs[signs.lastIndex] = sign(say.last(), marks)
      marks = ""
      (fold[c] ?: c).let { if (it in Reader.SOUNDS) { say.append(it); signs += OPEN } }
    }
    if (say.isEmpty() || say.length > 40 || say.contentEquals(word) && signs.all { it == OPEN }) return null
    for (k in 0 until signs.lastIndex) if (signs[k] != OPEN && signs[k + 1] == OPEN) {  // خانِه، خُوش: the vowel is written once, and belongs to the ه or و
      val v = signs[k] % 8
      if (say[k + 1] == 'ه' && k + 1 == signs.lastIndex && (v == A || v == E) || say[k + 1] == 'و' && v == O) { signs[k] -= v; signs[k + 1] = v }
    }
    signs[signs.lastIndex] = bare(say.last(), signs.last())
    fun fits(r: Reading) = signs.indices.all { signs[it] == OPEN || signs[it] == r.signs[it] || signs[it] >= SAID && signs[it] + SAID == r.signs[it] }  // a doubled letter is often not marked
    return Saying(say.toString(), (if (say.contentEquals(word)) offered.find(::fits)?.signs else null) ?: signs)
  }

  private fun sign(letter: Char, marks: String): Int {
    val v = if (FATHA in marks || TANVIN in marks) A else if (KASRA in marks) E else if (DAMMA in marks) O else if (SMALL_ALEF in marks) LONG_A else 0
    return if (TANVIN in marks && letter == 'ا' || SMALL_ALEF in marks && letter in "اوی") v else (if (SHADDA in marks) TWICE else SAID) + v
  }

  /**
   * The signs that are said for a word whose reading is known: only the ezafe, or the vowel before an ending ([joined]), is chosen by the [odds] of this
   * place, and what is open.
   */
  fun settle(known: List<Int>, joined: Boolean, odds: (letter: Int, sign: Int) -> Float): List<Int> = known.mapIndexed { k, s ->
    val ways = when {
      s == OPEN -> 0 until Reader.SIGNS
      k < known.lastIndex -> return@mapIndexed s
      joined -> if (s >= SAID && s % 8 == 0) s until s + 8 else return@mapIndexed s
      else -> listOfNotNull(s, ezafe(s))
    }
    ways.maxBy { odds(k, it) }
  }

  /** Whether the word whose last letter is at [last] goes on after a half space. */
  fun joined(text: String, last: Int): Boolean {
    var end = last + 1
    while (end < text.length && text[end] in MARKS) end++
    return text.getOrNull(end) == HALF
  }
}
