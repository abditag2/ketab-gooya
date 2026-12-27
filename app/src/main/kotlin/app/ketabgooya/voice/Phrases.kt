package app.ketabgooya.voice

/**
 * What the voice says in one breath: a whole sentence. Every piece starts anew, in tone too, so a sentence is cut only when
 * it is longer than the voice was tried with, at a comma if there is one or else where a reader could breathe.
 */
object Phrases {
  const val MOST = 80  // tokens, about 15 seconds; two sentences of 104 and 110 were said well too
  private const val FEW = 9
  private val TIED = setOf("be", "?az", "dar", "bA", "bar", "barAye", "va", "ke", "tA", "har", "?in", "?An", "yek", "bi", "Ce", "?agar", "?u")  // belong to the next word
  private val OPENERS = setOf("va", "tA", "?ammA", "vali", "yA", "Con", "zirA", "?agar", "balke")

  /** [clauses] in phonemes, with ezafes marked `-e`, as phrases ready for the voice. A phrase that ends at a comma keeps it: the voice pauses there. */
  fun cut(clauses: List<String>, tokenizer: PhonemeTokenizer): List<String> {
    val w = clauses.map { c -> c.split(' ').filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }.flatMap { it.dropLast(1) + (it.last() + ",") }
    val size = w.map { tokenizer.encode(plain(it.removeSuffix(","))).size }  // tokens never reach over a space
    val cost = DoubleArray(w.size + 1) { if (it == 0) 0.0 else Double.MAX_VALUE }
    val from = IntArray(w.size + 1)
    for (end in 1..w.size) {
      var n = 0
      for (start in end - 1 downTo 0) {
        n += size[start]
        if (n > MOST && end - start > 1) break
        val room = (MOST - n).toDouble() / MOST
        val c = cost[start] + 10 + (if (n < FEW) 10 else 0) + (if (start == 0) 0.0 else seam(w[start - 1], w[start])) + 10 * room * room
        if (c < cost[end]) {
          cost[end] = c
          from[end] = start
        }
      }
    }
    val out = ArrayDeque<String>()
    var end = w.size
    while (end > 0) {
      val words = w.subList(from[end], end)
      out.addFirst(words.joinToString(" ") { plain(it.removeSuffix(",")) } + if (words.last().endsWith(",")) "," else "")
      end = from[end]
    }
    return out
  }

  private fun plain(word: String) = word.replace("-", "").replace('Z', ';')

  /** How bad a cut between two words is. */
  private fun seam(before: String, after: String): Double = when {
    before.endsWith(",") -> 0.0
    before.endsWith("-e") || before.endsWith("-ye") || before in TIED || after == "rA" -> 40.0
    after == "ke" -> 25.0  // `va goft | ke` leaves the voice waiting for the rest, and it makes something up
    after in OPENERS -> 8.0
    before == "rA" -> 10.0
    else -> 14.0
  }
}
