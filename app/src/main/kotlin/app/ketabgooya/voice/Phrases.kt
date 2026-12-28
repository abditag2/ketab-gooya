package app.ketabgooya.voice

/**
 * What the voice says in one go: a clause, from one comma or breath to the next. Every piece starts anew, in tone too, so
 * a clause is cut further only when it is longer than the voice was tried with, where a reader could take a breath.
 */
object Phrases {
  private const val MOST = 80  // tokens, about 15 seconds
  private const val FEW = 5
  private val TIED = setOf("be", "?az", "dar", "bA", "bar", "barAye", "va", "ke", "tA", "har", "?in", "?An", "yek", "bi", "Ce", "?agar", "?u")  // belong to the next word
  private val OPENERS = setOf("va", "tA", "?ammA", "vali", "yA", "Con", "zirA", "?agar", "balke")

  private fun text(w: List<String>) = w.joinToString(" ") { it.replace("-", "").replace("/", "").replace('Z', ';') }
  private fun words(s: String) = s.split(' ').filter { it.isNotEmpty() }

  /** Very short clauses go together with a neighbour: alone the voice says them badly. */
  fun join(clauses: List<String>, tokenizer: PhonemeTokenizer): List<String> {
    fun size(s: String) = tokenizer.encode(text(words(s))).size
    val out = mutableListOf<String>()
    for (c in clauses) {
      val last = out.lastOrNull()
      if (last != null && (size(last) < FEW || size(c) < FEW) && size("$last $c") <= MOST) out[out.lastIndex] = "$last $c" else out += c
    }
    return out
  }

  /**
   * A clause as the pieces between the breaths that a narrator would take in it (words that end in `/`). A breath that
   * would leave a piece too short for the voice is not taken.
   */
  fun breaths(clause: String, tokenizer: PhonemeTokenizer): List<String> {
    val w = words(clause)
    fun enough(part: List<String>) = part.size >= 2 && tokenizer.encode(text(part)).size >= FEW
    val out = mutableListOf<String>()
    var from = 0
    for (i in 0 until w.lastIndex) {
      if (w[i].endsWith("/") && enough(w.subList(from, i + 1)) && enough(w.subList(i + 1, w.size))) {
        out += w.subList(from, i + 1).joinToString(" ") { it.removeSuffix("/") }
        from = i + 1
      }
    }
    return out + w.subList(from, w.size).joinToString(" ") { it.removeSuffix("/") }
  }

  /** [clause] in phonemes, with ezafes marked `-e`, as phrases ready for the voice. */
  fun cut(clause: String, tokenizer: PhonemeTokenizer): List<String> {
    val w = words(clause)
    val cost = DoubleArray(w.size + 1) { if (it == 0) 0.0 else Double.MAX_VALUE }
    val from = IntArray(w.size + 1)
    for (end in 1..w.size) for (start in end - 1 downTo 0) {
      val n = tokenizer.encode(text(w.subList(start, end))).size
      if (n > MOST && end - start > 1) break
      val c = cost[start] + 10 + (if (n < FEW) 6 else 0) + (if (start == 0) 0.0 else seam(w[start - 1], w[start])) + (MOST - n) * (MOST - n) / 40.0
      if (c < cost[end]) {
        cost[end] = c
        from[end] = start
      }
    }
    val out = ArrayDeque<String>()
    var end = w.size
    while (end > 0) {
      out.addFirst(text(w.subList(from[end], end)))
      end = from[end]
    }
    return out
  }

  /** How bad a cut between two words is. */
  private fun seam(before: String, after: String): Double = when {
    before.endsWith("-e") || before.endsWith("-ye") || before in TIED || after == "rA" -> 30.0
    after == "ke" -> 12.0  // `va goft | ke` leaves the voice waiting for the rest, and it makes something up
    after in OPENERS -> 0.0
    before == "rA" -> 2.0
    else -> 5.0
  }
}
