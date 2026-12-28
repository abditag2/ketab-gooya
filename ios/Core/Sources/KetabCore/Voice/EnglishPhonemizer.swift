// Derived from https://github.com/mallahyari/tiny-ava (Apache-2.0). Modified for Ketab Gooya.
import Foundation

/// English words in the sounds of Persian: tiny-voca's Apache-2.0 dictionary (`lexicon_en.tsv`), then endings, then
/// letter-to-sound rules.
public final class EnglishPhonemizer {
  private let lexicon: [String: String]

  public init(lexicon: [String: String]) {
    self.lexicon = lexicon
  }

  /// Reads `lexicon_en.tsv`: a word, a tab, its sounds.
  public static func load(_ file: URL) throws -> EnglishPhonemizer {
    let data = try Data(contentsOf: file)
    var lex: [String: String] = [:]
    lex.reserveCapacity(130_000)
    data.withUnsafeBytes { (bytes: UnsafeRawBufferPointer) in
      var start = 0
      var tab = -1
      for i in 0...bytes.count {
        let b: UInt8 = i < bytes.count ? bytes[i] : 0x0A
        if b == 0x09 && tab < 0 {
          tab = i
        } else if b == 0x0A {
          if tab > start {
            var end = i
            if end > tab + 1 && bytes[end - 1] == 0x0D { end -= 1 }
            let word = String(decoding: UnsafeRawBufferPointer(rebasing: bytes[start..<tab]), as: UTF8.self)
            lex[word] = String(decoding: UnsafeRawBufferPointer(rebasing: bytes[(tab + 1)..<end]), as: UTF8.self)
          }
          start = i + 1
          tab = -1
        }
      }
    }
    return EnglishPhonemizer(lexicon: lex)
  }

  /// English sounds as a Persian reader says them.
  private static let PERSIAN: [String: String] = [
    "p": "p", "b": "b", "t": "t", "d": "d", "k": "k", "ɡ": "g", "f": "f", "v": "v", "θ": "t", "ð": "d",
    "s": "s", "z": "z", "ʃ": "S", "ʒ": "Z", "h": "h", "m": "m", "n": "n", "ŋ": "ng", "l": "l", "ɹ": "r",
    "j": "y", "w": "v", "tʃ": "C", "dʒ": "j", "ɾ": "t", "ʔ": "t",
    "ə": "e", "ɐ": "e", "ɚ": "er", "ᵻ": "i", "ɪ": "i", "i": "i", "iː": "i", "ɛ": "e", "æ": "a", "ʌ": "A",
    "ɑː": "A", "ɔ": "o", "ɔː": "o", "ʊ": "u", "uː": "u", "ɜː": "er", "eɪ": "ey", "aɪ": "Ay", "ɔɪ": "oy",
    "oʊ": "o", "aʊ": "Ao", "iə": "iye", "oː": "o", "ɑːɹ": "Ar", "ɔːɹ": "or", "oːɹ": "or", "ɪɹ": "ir",
    "ɛɹ": "er", "ʊɹ": "ur", "aɪɚ": "Ayer", "aɪə": "Aye", "əl": "el", "n̩": "en",
  ]

  public static func persianSounds(_ ipa: String) -> String {
    let s = ipa.split(" ").map { PERSIAN[$0.trim { $0 == "ˈ" || $0 == "ˌ" }] ?? "" }.joined().replace("rr", "r")
    let c = s.chars
    if c.isEmpty { return s }
    if c[0].isIn("aAeoiu") { return "?" + s }
    if c[0] == "s" && c.count > 1 && !c[1].isIn("aAeoiuy") { return "?e" + s }  // Persian words do not start with st, sp, sk
    return s
  }

  private static let LETTER_NAMES: [Char: String] = [
    "a": "ˈeɪ", "b": "b ˈiː", "c": "s ˈiː", "d": "d ˈiː", "e": "ˈiː",
    "f": "ˈɛ f", "g": "dʒ ˈiː", "h": "ˈeɪ tʃ", "i": "ˈaɪ", "j": "dʒ ˈeɪ",
    "k": "k ˈeɪ", "l": "ˈɛ l", "m": "ˈɛ m", "n": "ˈɛ n", "o": "ˈoʊ",
    "p": "p ˈiː", "q": "k j ˈuː", "r": "ˈɑːɹ", "s": "ˈɛ s", "t": "t ˈiː",
    "u": "j ˈuː", "v": "v ˈiː", "w": "d ˈʌ b əl j uː", "x": "ˈɛ k s",
    "y": "w ˈaɪ", "z": "z ˈiː",
  ]

  private static let CAMEL = Rx("([a-z])([A-Z])")
  private static let JOINERS = Rx("[_/@#]+")
  private static let CLAUSE_MARKS = Rx("[.,?!;:—…]")
  private static let WORD = Rx("[A-Za-z]+(?:'[A-Za-z]+)?|\\d+")
  private static let PERCENT = Rx("(\\d+)\\s*%")
  private static let SPELLED: Set<String> = ["AI", "UI", "UX", "ID", "OS", "TV", "PC", "OK", "AD", "FT"]

  /// Each clause of an English text in the Persian phonemes that `Pronouncer` writes.
  public func clauses(_ rawText: String) -> [String] {
    let spaced = Self.JOINERS.replace(Self.CAMEL.replace(normalizeEnglish(rawText), template: "$1 $2"), " ")  // CaptainPhoenix
    return Self.CLAUSE_MARKS.split(spaced).map { clause in
      Self.WORD.findAll(clause).flatMap { m -> [String] in
        let word = m.value
        if let c = word.firstChar, c.isDigit { return englishIntWords(Int64(word) ?? 0).split(" ") }
        return [word]
      }.filter { !$0.isBlank }.map { Self.persianSounds(lookupWord($0)) }.filter { !$0.isEmpty }.joined(separator: " ")
    }.filter { !$0.isEmpty }
  }

  private func lookupWord(_ word: String) -> String {
    let lower = word.lowercased()
    if let known = lexicon[lower] { return known }
    let n = lower.length

    // Acronym / all-caps short word (2..4 letters, e.g. AI, USB, PDF, VPN, FT)
    let capitals = word.all { (0x41...0x5A).contains($0.value) }
    if (2...4).contains(word.length) && capitals && !word.any({ $0.isIn("AEIOU") }) || Self.SPELLED.contains(word) {
      return lower.unicodeScalars.compactMap { Self.LETTER_NAMES[$0] }.joined(separator: " ")
    }

    // Possessive / plural / tense morphology fallback
    if lower.endsWith("'s"), let w = lexicon[lower.dropEnd(2)] { return "\(w) z" }
    if lower.endsWith("ies") && n > 4, let w = lexicon[lower.dropEnd(3) + "y"] { return "\(w) z" }
    if lower.endsWith("es") && n > 3, let w = lexicon[lower.dropEnd(2)] { return "\(w) ɪ z" }
    if lower.endsWith("s") && n > 2, let w = lexicon[lower.dropEnd(1)] { return "\(w) z" }
    if lower.endsWith("ing") && n > 5 {
      let stem = lower.dropEnd(3)
      if let w = lexicon[stem] ?? lexicon[stem + "e"] { return "\(w) ɪ ŋ" }
    }
    if lower.endsWith("ed") && n > 4 {
      let stem = lower.dropEnd(2)
      if let w = lexicon[stem] ?? lexicon[stem + "e"] { return "\(w) d" }
    }
    if lower.endsWith("ly") && n > 4, let w = lexicon[lower.dropEnd(2)] { return "\(w) l i" }

    // Letter-to-sound rules for names nobody has listed: no word is ever dropped
    return ruleFallback(lower)
  }

  private static let PAIRS: [(String, [String])] = [
    ("tion", ["ʃ", "ə", "n"]), ("ch", ["tʃ"]), ("sh", ["ʃ"]), ("th", ["θ"]), ("ph", ["f"]), ("ng", ["ŋ"]),
    ("ee", ["iː"]), ("ea", ["iː"]), ("oo", ["uː"]), ("ou", ["aʊ"]), ("ow", ["aʊ"]), ("ai", ["eɪ"]), ("ay", ["eɪ"]), ("ck", ["k"]),
  ]
  private static let SINGLE: [Char: String] = [
    "a": "æ", "b": "b", "c": "k", "d": "d", "e": "ɛ", "f": "f", "g": "ɡ", "h": "h", "i": "ɪ", "j": "dʒ", "k": "k", "l": "l",
    "m": "m", "n": "n", "o": "ɑː", "p": "p", "q": "k", "r": "ɹ", "s": "s", "t": "t", "u": "ʌ", "v": "v", "w": "w", "x": "k s",
    "y": "j", "z": "z",
  ]

  private func ruleFallback(_ word: String) -> String {
    let c = word.chars
    var out: [String] = []
    var i = 0
    while i < c.count {
      let rem = String(chars: c[i...])
      if let (letters, sounds) = Self.PAIRS.first(where: { rem.startsWith($0.0) }) {
        out += sounds
        i += letters.length
      } else {
        if let mapped = Self.SINGLE[c[i]] { out.append(mapped) }
        i += 1
      }
    }
    return out.joined(separator: " ")
  }

  private func normalizeEnglish(_ text: String) -> String {
    let s = text.replace("’", "'").replace("‘", "'").replace("“", "\"").replace("”", "\"").replace("–", "—").replace("...", "…")
    return Self.PERCENT.replace(s) { "\(self.englishIntWords(Int64($0.groups[1]) ?? 0)) percent" }.trim()
  }

  private static let ONES = ["", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
                             "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"]
  private static let TENS = ["", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"]

  private func englishIntWords(_ n: Int64) -> String {
    if n == 0 { return "zero" }
    if n < 0 { return "minus " + englishIntWords(-n) }
    if n >= 1_000_000 { return String(n).unicodeScalars.map { englishIntWords(Int64(digitValue($0) ?? 0)) }.joined(separator: " ") }
    func under1000(_ x: Int) -> String {
      var parts: [String] = []
      if x >= 100 { parts.append("\(Self.ONES[x / 100]) hundred") }
      let r = x % 100
      if (1...19).contains(r) {
        parts.append(Self.ONES[r])
      } else if r >= 20 {
        parts.append(Self.TENS[r / 10])
        if r % 10 > 0 { parts.append(Self.ONES[r % 10]) }
      }
      return parts.joined(separator: " ")
    }
    var parts: [String] = []
    if n >= 1000 { parts.append("\(under1000(Int(n / 1000))) thousand") }
    if n % 1000 > 0 { parts.append(under1000(Int(n % 1000))) }
    return parts.joined(separator: " ")
  }
}
