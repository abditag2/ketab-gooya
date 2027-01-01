package app.ketabgooya.voice

import kotlin.math.exp
import kotlin.math.min

/**
 * Where a reader takes a breath though no comma is printed. Half of the pauses of a narrator are at such places. The table
 * was learned from the pauses in 86 narrated recordings (ketab-voice, `breaks.py`): a weight for the word before a gap, the
 * two words after it, their ends, and how far the last and the next punctuation mark are. `fact<TAB>weight` a line; the
 * first line, with no fact, is the constant.
 */
class Breaths(lines: Sequence<String>) {
  private val weights = HashMap<String, Float>()

  init {
    for (line in lines) {
      val tab = line.indexOf('\t')
      if (tab >= 0) weights[line.substring(0, tab)] = line.substring(tab + 1).toFloat()
    }
  }

  /**
   * [clauses]: the written words of one sentence, clause by clause. Gives for each clause the places of the words after
   * which a narrator would pause. Never after the last word of a clause: a mark is there.
   */
  fun after(clauses: List<List<String>>) = places(clauses) { it >= SURE }

  /** The same for the words after which hardly any narrator would. */
  fun never(clauses: List<List<String>>) = places(clauses) { it < NEVER }

  private fun places(clauses: List<List<String>>, chosen: (Double) -> Boolean): List<Set<Int>> {
    val all = clauses.flatten().map(::plain)
    var first = 0
    return clauses.map { clause ->
      val from = first
      first += clause.size
      var letters = 0
      (0 until clause.lastIndex).filter { i ->
        letters += clause[i].length
        val w = all[from + i]
        val n = all[from + i + 1]
        val sum = weight("") + weight("mark=none") + weight("w=$w") + weight("n=$n") + weight("n2=" + (all.getOrNull(from + i + 2) ?: "$")) +
          weight("end=" + w.takeLast(2)) + weight("nstart=" + n.take(2)) +
          weight("since") * min(i + 1, 30) / 10 + weight("letters") * min(letters, 150) / 50 + weight("until") * min(clause.lastIndex - i, 30) / 10 +
          weight("len") * clause[i].length / 5 + weight("nlen") * clause[i + 1].length / 5
        chosen(1.0 / (1 + exp(-sum)))
      }.toSet()
    }
  }

  private fun weight(fact: String) = weights[fact] ?: 0f

  private companion object {
    const val SURE = 0.5  // of the pauses put at this, two in three are the narrator's own
    const val NEVER = 0.05
    val MARKS = Regex("[\\u064b-\\u0655\\u0670\\u0640]")

    fun plain(word: String) = MARKS.replace(word, "")
  }
}
