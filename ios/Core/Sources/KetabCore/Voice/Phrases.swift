import Foundation

/// What the voice says in one go: a clause, from one comma or breath to the next. Every piece starts anew, in tone too, so
/// a clause is cut further only when it is longer than the voice was tried with, where a reader could take a breath.
public enum Phrases {
  private static let MOST = 80  // tokens, about 15 seconds
  private static let FEW = 5
  // belong to the next word
  private static let TIED: Set<String> = ["be", "?az", "dar", "bA", "bar", "barAye", "va", "ke", "tA", "har", "?in", "?An", "yek", "bi", "Ce", "?agar", "?u"]
  private static let OPENERS: Set<String> = ["va", "tA", "?ammA", "vali", "yA", "Con", "zirA", "?agar", "balke"]

  private static func text(_ w: ArraySlice<String>) -> String {
    w.map { $0.replace("-", "").replace("/", "").replace("Z", ";") }.joined(separator: " ")
  }

  private static func words(_ s: String) -> [String] { s.split(" ").filter { !$0.isEmpty } }

  /// Very short clauses go together with a neighbour: alone the voice says them badly.
  public static func join(_ clauses: [String], _ tokenizer: PhonemeTokenizer) -> [String] {
    func size(_ s: String) -> Int { tokenizer.encode(text(words(s)[...])).count }
    var out: [String] = []
    for c in clauses {
      if let last = out.last, size(last) < FEW || size(c) < FEW, size("\(last) \(c)") <= MOST {
        out[out.count - 1] = "\(last) \(c)"
      } else {
        out.append(c)
      }
    }
    return out
  }

  /// A clause as the pieces between the breaths that a narrator would take in it (words that end in `/`). A breath that
  /// would leave a piece too short for the voice is not taken.
  public static func breaths(_ clause: String, _ tokenizer: PhonemeTokenizer) -> [String] {
    let w = words(clause)
    func enough(_ part: ArraySlice<String>) -> Bool { part.count >= 2 && tokenizer.encode(text(part)).count >= FEW }
    func plain(_ part: ArraySlice<String>) -> String { part.map { $0.removeSuffix("/") }.joined(separator: " ") }
    var out: [String] = []
    var from = 0
    for i in 0..<max(0, w.count - 1) where w[i].endsWith("/") && enough(w[from...i]) && enough(w[(i + 1)...]) {
      out.append(plain(w[from...i]))
      from = i + 1
    }
    return out + [plain(w[from...])]
  }

  /// `clause` in phonemes, with ezafes marked `-e`, as phrases ready for the voice.
  public static func cut(_ clause: String, _ tokenizer: PhonemeTokenizer) -> [String] {
    let w = words(clause)
    var cost = [Double](repeating: .greatestFiniteMagnitude, count: w.count + 1)
    cost[0] = 0
    var from = [Int](repeating: 0, count: w.count + 1)
    if w.isEmpty { return [] }
    for end in 1...w.count {
      for start in stride(from: end - 1, through: 0, by: -1) {
        let n = tokenizer.encode(text(w[start..<end])).count
        if n > MOST && end - start > 1 { break }
        let c = cost[start] + 10 + (n < FEW ? 6 : 0) + (start == 0 ? 0.0 : seam(w[start - 1], w[start])) + Double((MOST - n) * (MOST - n)) / 40.0
        if c < cost[end] {
          cost[end] = c
          from[end] = start
        }
      }
    }
    var out: [String] = []
    var end = w.count
    while end > 0 {
      out.insert(text(w[from[end]..<end]), at: 0)
      end = from[end]
    }
    return out
  }

  /// How bad a cut between two words is.
  private static func seam(_ before: String, _ after: String) -> Double {
    if before.endsWith("-e") || before.endsWith("-ye") || TIED.contains(before) || after == "rA" { return 30 }
    if after == "ke" { return 12 }  // `va goft | ke` leaves the voice waiting for the rest, and it makes something up
    if OPENERS.contains(after) { return 0 }
    if before == "rA" { return 2 }
    return 5
  }
}

/// The voice's SentencePiece BPE over phonemes: the best-ranked pair of neighbours is joined until none is left.
public final class PhonemeTokenizer {
  private let ids: [String: Int]
  private let scores: [Float]

  public init(ids: [String: Int], scores: [Float]) {
    self.ids = ids
    self.scores = scores
  }

  public func encode(_ text: String) -> [Int] {
    var parts = ("▁" + Rx.spaces.replace(text.trim(), "▁")).unicodeScalars.map { String($0) }
    while true {
      var best = -1
      var score = -Float.infinity
      if parts.count > 1 {
        for i in 0..<(parts.count - 1) {
          guard let id = ids[parts[i] + parts[i + 1]] else { continue }
          if scores[id] > score {
            score = scores[id]
            best = i
          }
        }
      }
      if best < 0 { break }
      parts[best] += parts.remove(at: best + 1)
    }
    return parts.map { ids[$0] ?? 0 }
  }

  public static func load(_ file: URL) throws -> PhonemeTokenizer {
    let json = try JSONSerialization.jsonObject(with: Data(contentsOf: file))
    guard let pieces = (json as? [String: Any])?["pieces"] as? [[Any]] else { throw Failure("pocket_tokens.json is not a list of pieces") }
    var ids: [String: Int] = [:]
    var scores: [Float] = []
    for (i, p) in pieces.enumerated() {
      guard p.count > 1, let piece = p[0] as? String, let score = p[1] as? NSNumber else { throw Failure("pocket_tokens.json is not a list of pieces") }
      ids[piece] = i
      scores.append(score.floatValue)
    }
    return PhonemeTokenizer(ids: ids, scores: scores)
  }
}
