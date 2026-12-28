import Foundation

/// How common words are said: `word<TAB>sounds[|other sounds]`, the usual way first, counted in public data (HomoRich, CC0)
/// with corrections of our own. The model guesses every word from its letters and sometimes gives a common word the wrong
/// vowels. What it said stays when the table allows it; otherwise the usual way is said. Whether an ezafe follows is still
/// the model's decision: only it has seen the sentence.
public final class WordSounds {
  private var table: [String: [String]] = [:]

  public init(_ lines: [String]) {
    for line in lines {
      let word = line.substringBefore("\t")
      if line.has("\t") && !word.isEmpty { table[word] = line.substringAfter("\t").split("|") }
    }
  }

  public static func load(_ file: URL) throws -> WordSounds {
    WordSounds(try String(contentsOf: file, encoding: .utf8).lines())
  }

  /// `said`: the model's sounds for `written`, an ezafe as `-e` or `-ye`. Gives the sounds of each written word; where the
  /// model wrote two words as one, or one as two, they are told apart by their letters.
  public func repair(_ written: [String], _ said: [String]) -> [String] {
    let words = written.map(Self.plain)
    var sounds = said
    if words.count != said.count {
      guard let apart = split(words, said) else { return said }
      sounds = apart
    }
    if words.contains(where: \.isEmpty) || sounds.contains(where: { Self.EZAFE.replace($0, "").isEmpty }) { return said }
    let right = unsaid(words, words.indices.map { word(words[$0], sounds[$0]) })
    return said.count > words.count ? spaced(right, sounds, said) : right
  }

  /// An ezafe that the model writes and a narrator does not say, counted in eight hours of recordings: on را and این, before
  /// را و که است برای از (not در: it is also a door), and a second one on a word that already has one (`bedune-ye`).
  private func unsaid(_ words: [String], _ sounds: [String]) -> [String] {
    sounds.enumerated().map { i, q -> String in
      guard let mark = Self.EZAFE.find(q), let last = words[i].lastChar else { return q }
      let base = q.dropEnd(mark.value.length)
      if last == "ی", let end = base.lastChar, end.isIn("Aou") { return q }  // barA-ye, ru-ye: the ending is the word's own
      if Self.NEVER.contains(words[i]) || i + 1 < words.count && Self.BEFORE.contains(words[i + 1]) { return base }
      if mark.value == "-ye" && base.endsWith("e") && !last.isIn("هیاوآء") { return base.dropEnd(1) + "-e" }
      return q
    }
  }

  /// A written word that the model said as two (`?a?sAb xordkon`) keeps the model's space, unless the table changed it.
  private func spaced(_ right: [String], _ sounds: [String], _ said: [String]) -> [String] {
    var ends = [0]
    for s in said { ends.append(ends[ends.count - 1] + s.length) }
    var at = 0
    return right.indices.map { i -> String in
      let from = ends.firstIndex(of: at) ?? -1
      at += sounds[i].length
      let to = ends.firstIndex(of: at) ?? -1
      return right[i] == sounds[i] && from >= 0 && to > from + 1 ? said[from..<to].joined(separator: " ") : right[i]
    }
  }

  private func word(_ w: String, _ said: String) -> String {
    let mark = Self.EZAFE.find(said)
    var base = letters(w, mark.map { said.dropEnd($0.value.length) } ?? said)
    var ezafe = mark != nil
    let last = w.lastChar ?? " "
    if last == "ی" && Self.INSIDE.containsMatchIn(base) {  // hAye is hA with its ezafe
      base = base.dropEnd(2)
      ezafe = true
    }
    if let ways = table[w] {
      let same = ways.first { Self.key($0) == Self.key(base) }
      if same == nil && !ezafe {
        for end in ["ye", "e"] where base.endsWith(end) {  // kenAre is kenAr with its ezafe
          let short = Self.key(base.dropEnd(end.length))
          if ways.contains(where: { Self.key($0) == short }) || !last.isIn("هیوا") && !ways[0].endsWith("e") { ezafe = true }
        }
      }
      base = same ?? ways[0]
    }
    if !ezafe { return base }
    return base + ((base.lastChar.map { $0.isIn("aeiouA") } ?? false) ? "-ye" : "-e")
  }

  /// Slips of the model that the letters show: `sh` for `S`, a lost `h` of the plural, endings such as `hAyaS`.
  private func letters(_ w: String, _ said: String) -> String {
    var q = said
    let missing = w.countChars { $0 == "ش" } - q.countChars { $0 == "S" }
    if missing > 0 { for _ in 0..<missing { q = Self.replaceFirst(q, "sh", "S") } }
    if w.has("ژ") && !q.has("Z") { q = Self.replaceFirst(q, "zh", "Z") }
    if (w.has("غ") || w.has("ق")) && !q.has("q") { q = Self.replaceFirst(q, "gh", "q") }
    if w.has("ها") && !q.has("hA"), let i = Self.lastIndex(q, "A"), i > 0 { q = q.take(i) + "h" + q.drop(i) }
    guard let end = Self.ENDS.first(where: { w.endsWith($0.0) }) else { return q }
    return end.1.replace(q, end.2)
  }

  private func split(_ words: [String], _ said: [String]) -> [String]? {
    if words.count > Self.LONGEST { return nil }
    var fits: [String] = []
    for w in words {
      guard let f = Spelling.fits(w) else { return nil }
      fits.append("(\(f)(?:-?ye|-?e)?)")
    }
    guard let m = Rx(fits.joined(separator: " ?")).matchEntire(said.joined()) else { return nil }
    return Array(m.groups.dropFirst())
  }

  private static let LONGEST = 40  // words in a clause that is still taken apart
  private static let EZAFE = Rx("-(ye|e)$")
  private static let NEVER: Set<String> = ["را", "این"]
  private static let BEFORE: Set<String> = ["را", "و", "که", "است", "برای", "از"]
  private static let INSIDE = Rx("[Aou]ye$")
  private static let DOUBLE = Rx("([^aeiouA])\\1")
  private static let MARKS = Rx("[\\u064b-\\u0655\\u0670\\u0640]")
  private static let ENDS: [(String, Rx, String)] = [
    ("هایشان", Rx("h?Aye?[sS]h?[aA]n$"), "hAyeSAn"), ("هایمان", Rx("h?Aye?m[aA]n$"), "hAyemAn"),
    ("هایتان", Rx("h?Aye?t[aA]n$"), "hAyetAn"), ("هایش", Rx("h?Ay[ae]S$"), "hAyaS"),
    ("هایم", Rx("h?Ay[ae]m$"), "hAyam"), ("هایت", Rx("h?Ay[ae]t$"), "hAyat"),
  ]

  /// Two ways to write the same sounds: a doubled consonant or not, a glottal stop or not.
  private static func key(_ q: String) -> String { DOUBLE.replace(q.replace("?", ""), template: "$1").replace("iy", "i") }

  private static func replaceFirst(_ s: String, _ old: String, _ new: String) -> String {
    let at = (s as NSString).range(of: old, options: .literal)
    return at.location == NSNotFound ? s : (s as NSString).replacingCharacters(in: at, with: new)
  }

  private static func lastIndex(_ s: String, _ part: String) -> Int? {
    let at = (s as NSString).range(of: part, options: [.literal, .backwards])
    return at.location == NSNotFound ? nil : at.location
  }

  private static let SAME: [Char: Char] = ["ي": "ی", "ك": "ک", "ۀ": "ه", "ة": "ه", "أ": "ا", "إ": "ا", "ؤ": "و"]

  static func plain(_ w: String) -> String { MARKS.replace(w.mapChars { SAME[$0] ?? $0 }, "") }
}

/// The sounds that the letters of a word allow, as a pattern; nil for a word with a letter it does not know.
public enum Spelling {
  private static let CONSONANTS: [Char: String] = {
    var out: [Char: String] = [:]
    for pair in "ب b,پ p,ت t,ط t,ث s,س s,ص s,ج j,چ C,ح h,خ x,د d,ذ z,ز z,ض z,ظ z,ر r,ژ Z,ش S,غ q,ق q,ف f,ک k,گ g,ل l,م m,ن n".split(",") {
      if let letter = pair.firstChar { out[letter] = pair.drop(2) }
    }
    return out
  }()
  private static let V = "[aeo]?"

  public static func fits(_ word: String) -> String? {
    struct Letter {
      let ch: Char
      let first: Bool
      let last: Bool
      let part: Int
    }
    var letters: [Letter] = []
    for (j, part) in word.split("\u{200c}").enumerated() {
      let chars = part.chars
      for (i, ch) in chars.enumerated() { letters.append(Letter(ch: ch, first: i == 0, last: i == chars.count - 1, part: j)) }
    }
    var out = ""
    for (n, l) in letters.enumerated() {
      let next: Char? = n + 1 < letters.count ? letters[n + 1].ch : nil
      let before: Char? = n > 0 ? letters[n - 1].ch : nil
      if let sound = CONSONANTS[l.ch] {
        out += sound + (l.first ? "" : "{1,2}") + V
        continue
      }
      switch l.ch {
      case "آ": out += "[?y]?A"
      case "ا":
        if l.first && (next == "ی" || next == "و") {
          out += "(?:[?y]?[aeo]?)"
        } else if l.first {
          out += l.part == 0 ? "(?:\\??[aeo])" : "(?:[?y]?[aeo])"
        } else if l.last {
          out += "(?:A|an)"
        } else {
          out += "A"
        }
      case "و": out += before == "خ" ? "(?:v{1,2}\(V)|u|o|ow|)" : "(?:v{1,2}\(V)|u|o|ow|uv\(V))"
      case "ی": out += l.last ? "(?:y{1,2}\(V)|i|ey|ay|iy\(V)|A)" : "(?:y{1,2}\(V)|i|ey|ay|iy\(V))"
      case "ه": out += l.last ? "(?:h|e|a|eh|ah)" : "(?:h{1,2}\(V))"
      case "ع": out += "\\?{0,2}\(V)"
      case "ئ", "ء": out += "[?y]?\(V)"
      case "\u{0654}": out += "(?:ye)?"
      default: return nil
      }
    }
    return out
  }
}
