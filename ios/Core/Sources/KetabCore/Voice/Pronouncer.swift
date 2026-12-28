import Foundation

/// Written Persian to phonemes with the short vowels and ezafes that the script leaves out (Homo-GE2PE, a ByT5 model).
/// The result uses `a A e o i u S C j Z q x ?` and marks an ezafe with `-e` or `-ye`.
public final class Pronouncer {
  private let encoder: Model
  private let decoder: Model
  private let sounds: WordSounds?

  public init(_ dir: URL, threads: Int) throws {
    encoder = try Model(dir.appendingPathComponent("g2p_encoder.onnx"), threads: threads)
    decoder = try Model(dir.appendingPathComponent("g2p_decoder.onnx"), threads: threads)
    let table = dir.appendingPathComponent("words.tsv")
    sounds = FileManager.default.fileExists(atPath: table.path) ? try WordSounds.load(table) : nil
  }

  /// The clauses of one sentence, normalised and without punctuation. The model knows whole sentences; a clause of a word
  /// or two can make it stutter (`ne na ne na`). Then the clause is said inside a sentence made around it.
  public func phonemes(_ clauses: [String]) throws -> [String] {
    try clauses.map { clause in
      let w = words(clause)
      var said: [String]
      if w.count == 1, let name = Self.LETTERS[w[0]] {
        said = [name]
      } else {
        said = try words(say(clause))
        if Self.stutters(said, w) { said = try inSentence(w) ?? words(Self.once(said.joined(separator: " "), w.count)) }
      }
      var right = sounds?.repair(w, said) ?? said  // common words as they are usually said
      if right.count == w.count { right = right.enumerated().map { i, p in Self.LETTERS[w[i]] ?? p } }
      return Self.LAST_EZAFE.replace(right.joined(separator: " "), "")
    }
  }

  private func inSentence(_ w: [String]) throws -> [String]? {
    var said = try Array(words(say("\(Self.CARRIER) \(w.joined(separator: " "))")).dropFirst(words(Self.CARRIER).count))
    if Self.stutters(said, w) { said = Array(said.prefix(w.count)) }
    return said.isEmpty ? nil : said
  }

  private func say(_ clause: String) throws -> String {
    let ids = PersianPhonemeMapper.byt5Encode(clause)
    var out: [Int] = []
    let encoded = try encoder.run(["input_ids": Tensor.longs(ids, [1, ids.count])])
    var feed: [String: Tensor] = [:]
    for i in 0..<Self.LAYERS {
      for name in ["cross_key_\(i)", "cross_value_\(i)"] {
        guard let t = encoded[name] else { throw Failure("the pronunciation model gave no \(name)") }
        feed[name] = t
      }
    }
    let empty = try Tensor.floats([], [1, Self.HEADS, 0, Self.HEAD_DIM])
    for name in Self.NAMES { feed["past_\(name)"] = empty }
    var token: Int64 = 0
    let limit = clause.length * 3 + 16
    while out.count < limit {
      feed["token"] = try Tensor.longs([token], [1, 1])
      let result = try decoder.run(feed)
      guard let logits = result["logits"]?.floats(), !logits.isEmpty else { throw Failure("the pronunciation model gave no sounds") }
      var best = 0
      for i in 1..<logits.count where logits[i] > logits[best] { best = i }
      token = Int64(best)
      if token == 1 { break }
      out.append(best)
      for name in Self.NAMES {
        guard let t = result["present_\(name)"] else { throw Failure("the pronunciation model gave no present_\(name)") }
        feed["past_\(name)"] = t
      }
    }
    return Self.toRepr1(PersianPhonemeMapper.byt5Decode(out))
  }

  private static let CARRIER = "او گفت که"
  private static let LAST_EZAFE = Rx("-y?e$")
  private static let LETTERS: [String: String] = Dictionary(
    uniqueKeysWithValues: "ا ?alef,ب be,پ pe,ت te,ث se,ج jim,چ Ce,ح he,خ xe,د dAl,ذ zAl,ر re,ز ze,ژ Ze,س sin,ش Sin,ص sAd,ض zAd,ط tA,ظ zA,ع ?eyn,غ qeyn,ف fe,ق qAf,ک kAf,گ gAf,ل lAm,م mim,ن nun,ه he,ی ye"
      .split(",").map { ($0.substringBefore(" "), $0.substringAfter(" ")) })
  private static let LAYERS = 2
  private static let HEADS = 6
  private static let HEAD_DIM = 64
  private static let NAMES = (0..<LAYERS).flatMap { ["key_\($0)", "value_\($0)"] }
  private static let MAP: [Char: Char] = ["/": "a", "a": "A", "@": "?", "$": "S", "c": "C", ";": "Z"]
  private static let EZAFE = Rx("(ye|e)1$")

  /// More words than written, and some of them again and again. More words alone are fine: `یکنفر` is `yek nafar`.
  static func stutters(_ said: [String], _ written: [String]) -> Bool {
    said.count > written.count && said.count - Set(said).count > written.count - Set(written).count
  }

  /// Now and then the model says the words of a short clause again (`Sab ke Sod Sod ke Sod`): what comes after `words` words and only repeats goes.
  public static func once(_ phonemes: String, _ words: Int) -> String {
    let all = phonemes.split(" ")
    let first = Array(all.prefix(words))
    return all.count > words && all.dropFirst(words).allSatisfy(first.contains) ? first.joined(separator: " ") : phonemes
  }

  /// The model's own alphabet to ours; its ezafe mark is a `1` after the vowel.
  static func toRepr1(_ s: String) -> String {
    s.split(" ").filter { !$0.isEmpty }.map { word in
      let w = word.mapChars { MAP[$0] ?? $0 }
      return EZAFE.replace(w) { "-" + $0.groups[1] }.replace("1", "").removePrefix("-")
    }.joined(separator: " ")
  }
}
