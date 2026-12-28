import Foundation

/// Prepares printed text for a voice: removes what only makes sense on paper and cuts it into short utterances.
public enum SpeechText {
  /// What the voice says in one go, and the silence after it.
  public struct Utterance: Equatable {
    public let text: String
    public var pauseMs: Int
  }

  private static let MAX_CHARS = 160
  private static let MAX_CLAUSE = 320  // words without any mark between them; the voice finds the places to breathe itself
  private static let PAUSE_CLAUSE = 180
  private static let PAUSE_NONE = 20
  private static let PAUSE_SENTENCE = 380
  public static let PAUSE_PARAGRAPH = 750

  private static let DIGIT = "[0-9۰-۹٠-٩]"
  private static let LETTER = "[\\u0621-\\u064A\\u066E-\\u06D3\\u06FA-\\u06FC]"

  private static let BRACKET_MARK = Rx("\\s?[(\\[]\\s?(?:\(DIGIT){1,3}|\\*+)\\s?[)\\]]")
  private static let GLUED_MARK = Rx("(?<=\(LETTER))(?:\(DIGIT){1,2}|\\*+)(?!\(DIGIT))(?=[\\s.,،؛:!؟»)]|$)")
  private static let OLD_YE = Rx("ة(?:\\u0654|(?=\\s(?!ال)))")  // `خونة تو`, as old books print `خونه‌ی تو`; not `دایرة المعارف`
  private static let STARS = Rx("[*†‡■□●•▪◆]+")
  private static let LINK = Rx("(?:https?://|www\\.)\\S+|\\b[\\w-]+(?:\\.[\\w-]+)*\\.(?:com|ir|org|net|me)\\b\\S*|[@＠]\\w+")
  private static let THOUSANDS = Rx("(?<=\(DIGIT))[٬,](?=\(DIGIT){3}(?!\(DIGIT)))")
  private static let DATE = Rx("(?<!\(DIGIT))(\(DIGIT){1,4})\\s?/\\s?(\(DIGIT){1,2})\\s?/\\s?(\(DIGIT){1,4})(?!\(DIGIT))")
  private static let RANGE = Rx("(?<=\(DIGIT))\\s?[-–—]\\s?(?=\(DIGIT))")
  private static let BROKEN_PREFIX = Rx("(?<=^|[\\s«(])(ن?می)[\\s\\u200c]+(?=\(LETTER))")
  private static let SPEAKER = Rx("^[_+×~–—-]+\\s*(?=\(LETTER))")  // `_سلام` and `+سلام` in the talk of novels from the web
  private static let SPACES = Rx("[\\s\\u00a0\\ufeff]+")
  // `نداری.تو هنوز`: many books have no space after the mark. Not after one letter: `م.ا. به‌آذین`, `ه.ش`.
  private static let GLUED_END = Rx("(?<=\(LETTER)[\(LETTER)\\u200c\\u064B-\\u0652]{0,30}\(LETTER)[\\u064B-\\u0652]?\\s?(?:[.!?؟…]{1,9}[»\"”)\\]]{0,2}|[»\"”)\\]]{1,2}[.!?؟…]{1,9}|[،؛:]))(?=[«\"“(\\[]?\(LETTER))")
  private static let SENTENCE_END = Rx("(?<=[!?؟]|(?<![.…])\\.)[»\"”)\\]]*\\s+")
  private static let CLAUSE_END = Rx("(?<=[،؛:;,—…]|\\.\\.)[»\"”)\\]]*\\s+")  // `...` is a breath, not an end: some books have it every few words
  private static let MONTHS = ["فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"]
  private static let ABBREVIATIONS: [(Rx, String)] = [
    (Rx("(?<!\(LETTER))ه\\s?\\.\\s?ش(?!\(LETTER))\\.?"), "هجری شمسی"),
    (Rx("(?<!\(LETTER))ه\\s?\\.\\s?ق(?!\(LETTER))\\.?"), "هجری قمری"),
    (Rx("(?<=\(DIGIT))\\s?ه[\\sـ.]{0,4}ق(?!\(LETTER))\\.?"), " هجری قمری"),  // ۶۶۸ هـق
    (Rx("(?<=\(DIGIT))\\s?ه[\\sـ.]{0,4}ش(?!\(LETTER))\\.?"), " هجری شمسی"),
    (Rx("(?<!\(LETTER))ق\\s?\\.\\s?م(?!\(LETTER))\\.?"), "قبل از میلاد"),
    (Rx("\\(\\s?(ص)\\s?\\)"), "صلی الله علیه و آله"),
    (Rx("\\(\\s?(ع)\\s?\\)"), "علیه السلام"),
    (Rx("(?<!\(LETTER))ص\\s?\\.\\s?(?=\(DIGIT))"), "صفحه "),
    (Rx("(?<!\(LETTER))ج\\s?\\.\\s?(?=\(DIGIT))"), "جلد "),
    (Rx("(?<!\(LETTER))دکتر\\s?\\."), "دکتر"),
  ]

  public static func persianDigits(_ n: Int) -> String { KetabCore.persianDigits(n) }

  private static func number(_ s: String) -> Int { s.unicodeScalars.reduce(0) { $0 * 10 + (digitValue($1) ?? 0) } }

  /// Cleans one paragraph; the words stay as printed.
  public static func clean(_ paragraph: String) -> String {
    var s = LINK.replace(paragraph, " ")
    for (pattern, words) in ABBREVIATIONS { s = pattern.replace(s, words) }
    s = BRACKET_MARK.replace(s, "")
    s = GLUED_MARK.replace(s, "")
    s = STARS.replace(s, " ")
    s = OLD_YE.replace(s, "ه\u{200c}ی")
    s = THOUSANDS.replace(s, "")
    s = DATE.replace(s, date)
    s = RANGE.replace(s, " تا ")
    s = GLUED_END.replace(s, " ")
    s = SPACES.replace(s, " ").trim()
    s = SPEAKER.replace(s, "")
    return BROKEN_PREFIX.replace(s) { $0.groups[1] + "\u{200c}" }
  }

  /// 1402/05/12 or 12/05/1402 in the Persian calendar is said with the month's name; other dates as three numbers.
  private static func date(_ m: Rx.Match) -> String {
    let (a, b, c) = (number(m.groups[1]), number(m.groups[2]), number(m.groups[3]))
    let (year, day) = m.groups[1].length == 4 ? (a, c) : (c, a)
    if !(1...12).contains(b) || !(1...31).contains(day) { return m.value.replace("/", " ") }
    return asPersianDigits((1200...1499).contains(year) ? "\(day) \(MONTHS[b - 1]) \(year)" : "\(day) \(b) \(year)")
  }

  private static let OPENERS: Set<String> = ["و", "ولی", "اما", "تا", "یا", "چون", "زیرا", "اگر", "بلکه", "وقتی"]

  /// A paragraph as utterances of about `MAX_CHARS` letters, cut at sentence ends, then clauses; only a huge clause is cut between words.
  public static func utterances(_ paragraph: String) -> [Utterance] {
    let text = clean(paragraph)
    var out: [Utterance] = []
    for sentence in SENTENCE_END.split(text) {
      let pieces = pack(sentence.trim())
      for (i, p) in pieces.enumerated() {
        let open = p.lastChar.map { $0.isLetterOrDigit || $0 == "\u{200c}" } ?? false
        let pause = i == pieces.count - 1 ? PAUSE_SENTENCE : open ? PAUSE_NONE : PAUSE_CLAUSE
        if p.any(\.isLetterOrDigit) { out.append(Utterance(text: p, pauseMs: pause)) }
      }
    }
    if !out.isEmpty { out[out.count - 1].pauseMs = PAUSE_PARAGRAPH }
    return out
  }

  private static func pack(_ sentence: String) -> [String] {
    if sentence.length <= MAX_CHARS { return [sentence] }
    let atoms = CLAUSE_END.split(sentence).flatMap { $0.length <= MAX_CLAUSE ? [$0] : breaths($0) }
    // joins neighbours with spaces while the result stays within MAX_CHARS
    var out: [String] = []
    for s in atoms {
      if let last = out.last, last.length + 1 + s.length <= MAX_CHARS { out[out.count - 1] = last + " " + s } else { out.append(s) }
    }
    return out
  }

  /// A clause too long even for the voice, cut before words that open a new thought where there are any.
  private static func breaths(_ clause: String) -> [String] {
    var out: [String] = []
    var words = clause.split(" ")[...]
    while !words.isEmpty {
      let w = Array(words)
      var fits = 0
      var size = 0
      while fits < w.count && (fits == 0 || size + w[fits].length < MAX_CLAUSE) {
        size += w[fits].length + 1
        fits += 1
      }
      if fits < w.count { fits = stride(from: fits, to: fits / 2, by: -1).first { OPENERS.contains(w[$0]) } ?? fits }
      out.append(w.prefix(fits).joined(separator: " "))
      words = words.dropFirst(fits)
    }
    return out
  }
}
