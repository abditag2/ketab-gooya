import Foundation

// The Android app is the model for this one, and its text rules are written for Kotlin strings: sequences of UTF-16
// units, with regular expressions that are ICU's on a phone. Swift's own string functions work on whole "characters",
// which glue a letter to the half-space (U+200C) or vowel mark after it, so `"می‌".hasSuffix("\u{200c}")` is false.
// Everything here therefore works on UTF-16 units or Unicode scalars, and keeps Kotlin's names and meanings.

public typealias Char = Unicode.Scalar

public extension Unicode.Scalar {
  var isLetter: Bool {
    switch properties.generalCategory {
    case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter: return true
    default: return false
    }
  }

  var isDigit: Bool { properties.generalCategory == .decimalNumber }
  var isLetterOrDigit: Bool { isLetter || isDigit }

  /// Kotlin's `isWhitespace`: the Unicode separators and the ASCII control characters that make space.
  var isSpace: Bool {
    switch properties.generalCategory {
    case .spaceSeparator, .lineSeparator, .paragraphSeparator: return true
    default: return (0x09...0x0D).contains(value) || (0x1C...0x1F).contains(value)
    }
  }

  func isIn(_ set: String) -> Bool { set.unicodeScalars.contains(self) }
}

public extension String {
  var chars: [Char] { Array(unicodeScalars) }

  init(chars: some Sequence<Char>) {
    var view = String.UnicodeScalarView()
    view.append(contentsOf: chars)
    self.init(view)
  }

  /// The length as Kotlin counts it.
  var length: Int { utf16.count }
  var firstChar: Char? { unicodeScalars.first }
  var lastChar: Char? { unicodeScalars.last }
  var isBlank: Bool { unicodeScalars.allSatisfy(\.isSpace) }

  func any(_ test: (Char) -> Bool) -> Bool { unicodeScalars.contains(where: test) }
  func all(_ test: (Char) -> Bool) -> Bool { unicodeScalars.allSatisfy(test) }
  func countChars(_ test: (Char) -> Bool) -> Int { unicodeScalars.reduce(0) { $0 + (test($1) ? 1 : 0) } }
  func keep(_ test: (Char) -> Bool) -> String { String(chars: unicodeScalars.filter(test)) }
  func mapChars(_ change: (Char) -> Char) -> String { String(chars: unicodeScalars.map(change)) }

  func trim(_ drop: (Char) -> Bool = { $0.isSpace }) -> String { trimStart(drop).trimEnd(drop) }

  func trimStart(_ drop: (Char) -> Bool = { $0.isSpace }) -> String {
    String(chars: unicodeScalars.drop(while: drop))
  }

  func trimEnd(_ drop: (Char) -> Bool = { $0.isSpace }) -> String {
    var c = chars
    while let l = c.last, drop(l) { c.removeLast() }
    return String(chars: c)
  }

  func has(_ part: String) -> Bool { (self as NSString).range(of: part, options: .literal).location != NSNotFound }
  func has(_ c: Char) -> Bool { unicodeScalars.contains(c) }

  func startsWith(_ part: String) -> Bool {
    part.isEmpty || (self as NSString).range(of: part, options: [.literal, .anchored]).location != NSNotFound
  }

  func endsWith(_ part: String) -> Bool {
    part.isEmpty || (self as NSString).range(of: part, options: [.literal, .anchored, .backwards]).location != NSNotFound
  }

  func removePrefix(_ part: String) -> String { startsWith(part) ? drop(part.length) : self }
  func removeSuffix(_ part: String) -> String { endsWith(part) ? dropEnd(part.length) : self }

  /// The UTF-16 units from `from` up to `to`.
  func sub(_ from: Int, _ to: Int) -> String {
    let n = length
    let a = Swift.min(Swift.max(0, from), n), b = Swift.min(Swift.max(a, to), n)
    return (self as NSString).substring(with: NSRange(location: a, length: b - a))
  }

  func take(_ n: Int) -> String { sub(0, n) }
  func drop(_ n: Int) -> String { sub(n, length) }
  func dropEnd(_ n: Int) -> String { sub(0, length - n) }

  /// Every piece between the separators, empty ones too.
  func split(_ separator: String) -> [String] { (self as NSString).components(separatedBy: separator) }

  func replace(_ old: String, _ new: String) -> String {
    (self as NSString).replacingOccurrences(of: old, with: new, options: .literal, range: NSRange(location: 0, length: length))
  }

  private func find(_ part: String, last: Bool = false) -> NSRange? {
    let r = (self as NSString).range(of: part, options: last ? [.literal, .backwards] : .literal)
    return r.location == NSNotFound ? nil : r
  }

  func substringBefore(_ part: String) -> String { find(part).map { sub(0, $0.location) } ?? self }
  func substringAfter(_ part: String) -> String { find(part).map { drop($0.location + $0.length) } ?? self }
  func substringBeforeLast(_ part: String, _ missing: String? = nil) -> String {
    find(part, last: true).map { sub(0, $0.location) } ?? missing ?? self
  }
  func substringAfterLast(_ part: String, _ missing: String? = nil) -> String {
    find(part, last: true).map { drop($0.location + $0.length) } ?? missing ?? self
  }

  /// Lines, whatever ends them.
  func lines() -> [String] { replace("\r\n", "\n").replace("\r", "\n").split("\n") }
}

/// A regular expression with the functions of Kotlin's `Regex`. On Android those are ICU's rules, as here.
public struct Rx {
  public struct Match {
    public let value: String
    /// The whole match and its groups; a group that took no part is empty.
    public let groups: [String]
    /// In UTF-16 units.
    public let range: Range<Int>
  }

  private let re: NSRegularExpression

  public init(_ pattern: String, ignoreCase: Bool = false) {
    // a pattern that does not compile is a mistake in the code, as in Kotlin
    re = try! NSRegularExpression(pattern: pattern, options: ignoreCase ? [.caseInsensitive] : [])
  }

  private func match(_ r: NSTextCheckingResult, _ s: NSString) -> Match {
    let groups = (0..<r.numberOfRanges).map { i -> String in
      let g = r.range(at: i)
      return g.location == NSNotFound ? "" : s.substring(with: g)
    }
    return Match(value: groups[0], groups: groups, range: r.range.location..<(r.range.location + r.range.length))
  }

  public func findAll(_ text: String) -> [Match] {
    let s = text as NSString
    return re.matches(in: text, range: NSRange(location: 0, length: s.length)).map { match($0, s) }
  }

  public func find(_ text: String) -> Match? {
    let s = text as NSString
    return re.firstMatch(in: text, range: NSRange(location: 0, length: s.length)).map { match($0, s) }
  }

  public func containsMatchIn(_ text: String) -> Bool { find(text) != nil }

  /// A match that is the whole text.
  public func matchEntire(_ text: String) -> Match? {
    let s = text as NSString
    let all = NSRange(location: 0, length: s.length)
    guard let r = re.firstMatch(in: text, options: .anchored, range: all) else { return nil }
    if r.range.length == all.length { return match(r, s) }
    // the first way to match may stop early where a longer one would reach the end
    let whole = try! NSRegularExpression(pattern: "(?:" + re.pattern + ")\\z", options: re.options)
    return whole.firstMatch(in: text, options: .anchored, range: all).map { match($0, s) }
  }

  public func matches(_ text: String) -> Bool { matchEntire(text) != nil }

  public func replace(_ text: String, _ change: (Match) -> String) -> String {
    let s = text as NSString
    var out = ""
    var at = 0
    for r in re.matches(in: text, range: NSRange(location: 0, length: s.length)) {
      out += s.substring(with: NSRange(location: at, length: r.range.location - at))
      out += change(match(r, s))
      at = r.range.location + r.range.length
    }
    return out + s.substring(from: at)
  }

  /// Puts `with` in place of every match, as it is written.
  public func replace(_ text: String, _ with: String) -> String { replace(text) { _ in with } }

  /// Puts a template in place of every match: `$1` is the first group.
  public func replace(_ text: String, template: String) -> String {
    re.stringByReplacingMatches(in: text, range: NSRange(location: 0, length: (text as NSString).length), withTemplate: template)
  }

  /// The pieces between the matches, empty ones too.
  public func split(_ text: String) -> [String] {
    let s = text as NSString
    var out: [String] = []
    var at = 0
    for r in re.matches(in: text, range: NSRange(location: 0, length: s.length)) {
      if r.range.length == 0 && (r.range.location == 0 || r.range.location == s.length) { continue }
      out.append(s.substring(with: NSRange(location: at, length: r.range.location - at)))
      at = r.range.location + r.range.length
    }
    out.append(s.substring(from: at))
    return out
  }

  public static func escape(_ literal: String) -> String { NSRegularExpression.escapedPattern(for: literal) }
}

/// Words of a text: what stands between runs of white space.
func words(_ s: String) -> [String] { Rx.spaces.split(s).filter { !$0.isEmpty } }

extension Rx {
  static let spaces = Rx("\\s+")
}

public func persianDigits(_ n: Int) -> String { asPersianDigits(String(n)) }

/// The digits 0 to 9 as ۰ to ۹; everything else stays.
public func asPersianDigits(_ s: String) -> String {
  s.mapChars { (0x30...0x39).contains($0.value) ? Char($0.value - 0x30 + 0x06F0)! : $0 }
}

/// The value of a digit in any of the three scripts that Persian books use, or nil.
func digitValue(_ c: Char) -> Int? {
  switch c.value {
  case 0x30...0x39: return Int(c.value - 0x30)
  case 0x06F0...0x06F9: return Int(c.value - 0x06F0)
  case 0x0660...0x0669: return Int(c.value - 0x0660)
  default: return nil
  }
}

/// A reader's message: one with Persian letters in it.
public struct Failure: Error, LocalizedError, Equatable {
  public let message: String
  public init(_ message: String) { self.message = message }
  public var errorDescription: String? { message }
}
