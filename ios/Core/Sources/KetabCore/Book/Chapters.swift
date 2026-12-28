import Foundation

/// One piece of a book in reading order, whatever file it came from.
public enum Part: Equatable {
  case title(String)
  case paragraph(String)

  public var text: String {
    switch self {
    case .title(let t), .paragraph(let t): return t
    }
  }

  public var isTitle: Bool {
    if case .title = self { return true }
    return false
  }
}

public struct Chapter: Equatable {
  public let title: String
  public var paragraphs: [String]

  public init(_ title: String, _ paragraphs: [String]) {
    self.title = title
    self.paragraphs = paragraphs
  }

  public var letters: Int { paragraphs.reduce(0) { $0 + $1.length } }
}

/// Cuts a book into chapters that make sensible audio files, not tiny and not hours long, while the book is still being
/// read: every `add` returns the chapters that are now complete, so the first can be heard long before the last page.
public final class Chapters {
  var title = ""
  var piece = 0  // of a chapter too long for one file
  var count = 0  // chapters given out
  var inSources = false  // a list of sources is not read aloud
  var body: [String] = []
  var size: Int { body.reduce(0) { $0 + $1.length } }

  public init() {}

  // A book without headings is cut where we like, so its first parts are short: listening can start sooner.
  private var limit: Int { !title.isEmpty ? Self.MAX_CHARS : min(Self.MAX_CHARS, Self.FIRST_CHARS << min(count, 8)) }

  public func add(_ p: Part) -> [Chapter] {
    var text = p.text.trim()
    if p.isTitle && Self.BARE_NUMBER.matches(text) { text = "فصل " + text.keep(\.isDigit) }
    if !text.any(\.isLetterOrDigit) { return [] }
    inSources = Self.SOURCES.matches(text) || inSources && !p.isTitle && !Self.isProse(text)
    if inSources || !p.isTitle && Self.CAPTION.containsMatchIn(text) { return [] }
    var out: [Chapter] = []
    if p.isTitle {
      if piece > 0 || size >= Self.MIN_CHARS {
        out += close()
        title = text
        piece = 0
      } else if title.isEmpty {
        title = text
      }
    } else if !body.isEmpty && size + text.length > limit {
      if piece == 0 { piece = 1 }
      out += close()
      piece += 1
    }
    body.append(text)  // the heading is read aloud too
    return out
  }

  public func finish() -> [Chapter] { close() }

  private func close() -> [Chapter] {
    if body.isEmpty { return [] }
    count += 1
    let name: String
    if title.isEmpty {
      name = "بخش \(persianDigits(count))"
    } else if piece > 0 {
      name = "\(title.take(80)) (\(persianDigits(piece)))"
    } else {
      name = title.take(80)
    }
    let c = Chapter(name, body)
    body = []
    return [c]
  }

  public static let MIN_CHARS = 600  // shorter "chapters" (a title page, a stray heading) join the next one
  public static let FIRST_CHARS = 6000  // about seven minutes
  public static let MAX_CHARS = 24_000  // about half an hour of speech

  private static let SOURCES = Rx(
    "[\\d۰-۹.\\-–ـ\\s]*((فهرست )?(منابع|م[اآ]خذ)( و (م[اآ]خذ|منابع))?|کتاب[\\s\u{200c}]?نامه|کتاب[\\s\u{200c}]?شناسی|(sources|references|bibliography|works cited)( (in )?\\w+)?)[\\s:.]*",
    ignoreCase: true)
  private static let BARE_NUMBER = Rx("[-ـ–.\\s]*[0-9۰-۹٠-٩]{1,3}[-ـ–.\\s]*")
  private static let N = "[0-9۰-۹٠-٩]{1,3}"
  private static let CAPTION = Rx("^\\(?(تصویر|شکل|نمودار|جدول|نقشه|عکس)\\s?(شماره.? )?\(N)\\s?[-ـ–:.].{0,200}$|^\\(?(منبع|م[اآ]خذ)\\s?:.{1,80}$")
  private static let YEAR = Rx("[0-9۰-۹٠-٩]{4}")

  /// Text of the book rather than an entry in a list of sources; so a missed heading cannot silence the rest.
  private static func isProse(_ t: String) -> Bool {
    t.length > 150 && !YEAR.containsMatchIn(t) && t.countChars { (0x0621...0x06CC).contains($0.value) } > t.length / 2
  }

  public static func of(_ parts: [Part]) -> [Chapter] {
    let c = Chapters()
    return parts.flatMap(c.add) + c.finish()
  }
}
