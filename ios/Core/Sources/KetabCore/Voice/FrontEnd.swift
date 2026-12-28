import Foundation

/// Text to clauses in phonemes. Foreign words are said in Persian sounds, as a Persian reader says them.
public final class FrontEnd {
  private let pronouncer: Pronouncer
  private let load: () throws -> EnglishPhonemizer
  private var loaded: EnglishPhonemizer?  // most books never need its big dictionary
  private let rules: [(Rx, String)]
  private let breaths: Breaths?

  public init(_ pronouncer: Pronouncer, corrections: [String: String], breaths: Breaths? = nil, english: @escaping () throws -> EnglishPhonemizer) {
    self.pronouncer = pronouncer
    self.breaths = breaths
    load = english
    rules = corrections.filter { !$0.key.isBlank }.sorted { $0.key.length > $1.key.length }.map { from, to in
      (Rx("(?<![\\p{L}\\p{N}\\u200c])\(Rx.escape(from))(?![\\p{L}\\p{N}\\u200c])"), to)
    }
  }

  public func clauses(_ text: String) throws -> [String] {
    var s = text
    for (pattern, to) in rules { s = pattern.replace(s, to) }
    var out: [String] = []
    var open = false  // the last clause goes on in the other language
    for span in LanguageSpanSplitter.split(s) {
      let said = try span.lang == .en ? english().clauses(span.text) : persian(span.text)
      guard let first = said.first, let start = span.text.firstChar, let end = span.text.lastChar else { continue }
      if open && !start.isIn(Self.MARKS) && !out.isEmpty { out[out.count - 1] += " " + first } else { out.append(first) }
      out += said.dropFirst()
      open = !end.isIn(Self.MARKS)
    }
    return out
  }

  private func english() throws -> EnglishPhonemizer {
    if let e = loaded { return e }
    let e = try load()
    loaded = e
    return e
  }

  /// A word that ends in `BREATH` is one after which a narrator would pause though no comma is printed.
  private func persian(_ text: String) throws -> [String] {
    let written = PersianPhonemeMapper.clauses(PersianTextNormalizer.normalize(text, convertEnglishUi: false)).filter { $0.any(\.isLetterOrDigit) }
    if written.isEmpty { return written }
    let words = written.map { c in c.split(" ").filter { !$0.isEmpty } }
    let pauses = breaths?.after(words)
    return try pronouncer.phonemes(written).enumerated().map { k, said -> String in
      let w = said.split(" ").filter { !$0.isEmpty }
      // the model wrote two words as one: no telling where
      guard let pauses, !pauses[k].isEmpty, w.count == words[k].count else { return said }
      return w.enumerated().map { i, p in pauses[k].contains(i) ? p + Self.BREATH : p }.joined(separator: " ")
    }.filter { !$0.isBlank }
  }

  public static let BREATH = "/"
  private static let MARKS = ".,;:!?،؛؟…—\"()«»"
}
