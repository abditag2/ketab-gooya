import Foundation

/// Where a reader takes a breath though no comma is printed. Half of the pauses of a narrator are at such places. The table
/// was learned from the pauses in 86 narrated recordings (ketab-voice, `breaks.py`): a weight for the word before a gap, the
/// two words after it, their ends, and how far the last and the next punctuation mark are. `fact<TAB>weight` a line; the
/// first line, with no fact, is the constant.
public final class Breaths {
  private var weights: [String: Float] = [:]

  public init(_ lines: [String]) {
    for line in lines where line.has("\t") {
      weights[line.substringBefore("\t")] = Float(line.substringAfter("\t").trim()) ?? 0
    }
  }

  public static func load(_ file: URL) throws -> Breaths {
    Breaths(try String(contentsOf: file, encoding: .utf8).lines())
  }

  /// `clauses`: the written words of one sentence, clause by clause. Gives for each clause the places of the words after
  /// which a narrator would pause. Never after the last word of a clause: a mark is there.
  public func after(_ clauses: [[String]]) -> [Set<Int>] {
    let all = clauses.flatMap { $0 }.map(Self.plain)
    var first = 0
    return clauses.map { clause -> Set<Int> in
      let from = first
      first += clause.count
      var letters = 0
      var out = Set<Int>()
      for i in 0..<max(0, clause.count - 1) {
        letters += clause[i].length
        let w = all[from + i]
        let n = all[from + i + 1]
        let n2 = from + i + 2 < all.count ? all[from + i + 2] : "$"
        // added one by one, in the order of the Kotlin, so that both give the same sum to the last bit
        var sum = weight("") + weight("mark=none")
        sum += weight("w=" + w)
        sum += weight("n=" + n)
        sum += weight("n2=" + n2)
        sum += weight("end=" + w.drop(max(0, w.length - 2)))
        sum += weight("nstart=" + n.take(2))
        sum += weight("since") * Float(min(i + 1, 30)) / 10
        sum += weight("letters") * Float(min(letters, 150)) / 50
        sum += weight("until") * Float(min(clause.count - 1 - i, 30)) / 10
        sum += weight("len") * Float(clause[i].length) / 5
        sum += weight("nlen") * Float(clause[i + 1].length) / 5
        if 1 / (1 + Float(Foundation.exp(Double(-sum)))) >= Self.SURE { out.insert(i) }
      }
      return out
    }
  }

  private func weight(_ fact: String) -> Float { weights[fact] ?? 0 }

  private static let SURE: Float = 0.5  // of the pauses put at this, two in three are the narrator's own
  private static let MARKS = Rx("[\\u064b-\\u0655\\u0670\\u0640]")

  private static func plain(_ word: String) -> String { MARKS.replace(word, "") }
}
