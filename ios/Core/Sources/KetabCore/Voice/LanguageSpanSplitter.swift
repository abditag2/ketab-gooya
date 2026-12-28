// Derived from https://github.com/mallahyari/tiny-ava (Apache-2.0). Modified for Ketab Gooya.
import Foundation

/// Splits mixed Persian + English text into clean monolingual spans and strips emojis and symbols that are not said.
public enum LanguageSpanSplitter {
  public enum Lang { case fa, en }

  public struct Span: Equatable {
    public let lang: Lang
    public let text: String
  }

  private static func isPersianLetter(_ ch: Char) -> Bool {
    let v = ch.value
    return (0x0600...0x06FF).contains(v) || (0x0750...0x077F).contains(v) || (0xFB50...0xFDFF).contains(v) || (0xFE70...0xFEFF).contains(v)
  }

  private static func isLatinLetter(_ ch: Char) -> Bool {
    (0x41...0x5A).contains(ch.value) || (0x61...0x7A).contains(ch.value)
  }

  /// Remove emojis and non-speech graphic symbols while preserving Persian, Latin, digits, diacritics & punctuation.
  public static func stripEmojisAndNoise(_ text: String) -> String {
    var out = String.UnicodeScalarView()
    for c in text.unicodeScalars {
      let cp = c.value
      let keep: Bool
      switch cp {
      case 0x0020...0x007E: keep = true  // ASCII
      case 0x0600...0x06FF: keep = true  // Arabic / Persian + diacritics
      case 0x200C: keep = true  // ZWNJ
      case 0x2014, 0x2013, 0x2026, 0x00AB, 0x00BB: keep = true  // — – … « »
      case 0x2018, 0x2019, 0x201C, 0x201D: keep = true  // smart quotes
      case 0x0A, 0x0D, 0x09: keep = true
      default: keep = false
      }
      out.append(keep ? c : " ")
    }
    return Rx.spaces.replace(String(out), " ").trim()
  }

  /// Split a cleaned utterance into contiguous FA and EN spans.
  /// Numbers/punctuation inherit the current (or nearest) language so `"یارو با ۲۰۶"` stays FA
  /// and `"version 2.0"` stays EN.
  public static func split(_ rawText: String, defaultLang: Lang = .fa) -> [Span] {
    let cleaned = stripEmojisAndNoise(rawText)
    if cleaned.isBlank { return [] }

    // Fast path: purely Persian (or purely English)
    let hasFa = cleaned.any(isPersianLetter)
    let hasEn = cleaned.any(isLatinLetter)
    if hasFa && !hasEn { return [Span(lang: .fa, text: cleaned)] }
    if hasEn && !hasFa { return [Span(lang: .en, text: cleaned)] }
    if !hasFa && !hasEn { return [Span(lang: defaultLang, text: cleaned)] }

    // Mixed sentence: group whitespace-separated tokens by script
    var out: [Span] = []
    var curLang: Lang?
    var buf: [String] = []

    func flush() {
      let s = buf.joined(separator: " ").trim()
      if !s.isEmpty, let l = curLang { out.append(Span(lang: l, text: s)) }
      buf = []
    }

    for tok in cleaned.split(" ") where !tok.isBlank {
      let tokLang: Lang = tok.any(isPersianLetter) ? .fa : tok.any(isLatinLetter) ? .en : (curLang ?? defaultLang)
      if curLang != nil && tokLang != curLang { flush() }
      curLang = tokLang
      buf.append(tok)
    }
    flush()
    return out
  }
}
