import Foundation

/// Text to clauses in phonemes. Foreign words are said in Persian sounds, as a Persian reader says them.
public final class FrontEnd {
  private let pronouncer: Pronouncer
  private let load: () throws -> EnglishPhonemizer
  private var loaded: EnglishPhonemizer?  // most books never need its big dictionary
  private let rules: [(Rx, String)]

  public init(_ pronouncer: Pronouncer, corrections: [String: String], english: @escaping () throws -> EnglishPhonemizer) {
    self.pronouncer = pronouncer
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

  private func persian(_ text: String) throws -> [String] {
    let clauses = PersianPhonemeMapper.clauses(PersianTextNormalizer.normalize(text, convertEnglishUi: false)).filter { $0.any(\.isLetterOrDigit) }
    return try clauses.isEmpty ? clauses : pronouncer.phonemes(clauses).filter { !$0.isBlank }
  }

  private static let MARKS = ".,;:!?،؛؟…—\"()«»"
}
