// Derived from https://github.com/mallahyari/tiny-ava (Apache-2.0). Modified for Ketab Gooya.
import Foundation

/// Persian text as the pronunciation model wants it:
/// - Arabic letters folded to Persian ones, keeping the short-vowel marks (ـَ ـِ ـُ ـّ)
/// - numbers, clock times (14:30), percentages (85%) and decimals as Persian words
public enum PersianTextNormalizer {
  private static let CHAR_MAP: [Char: Char] = [
    "\u{064a}": "\u{06cc}",  // ي -> ی
    "\u{0649}": "\u{06cc}",  // ى -> ی
    "\u{0643}": "\u{06a9}",  // ك -> ک
    "\u{0629}": "\u{0647}",  // ة -> ه
    "\u{06c0}": "\u{0647}",  // ۀ -> ه
    "\u{0623}": "\u{0627}",  // أ -> ا
    "\u{0625}": "\u{0627}",  // إ -> ا
    "\u{0671}": "\u{0627}",  // ٱ -> ا
    "\u{00a0}": " ",
    ",": "،",
    "?": "؟",
    ";": "؛",
    "–": "—",
    "―": "—",
    "\"": "«",
  ]

  private static let DROP_CHARS: Set<Char> = ["\u{0640}", "\u{200b}", "\u{200d}", "\u{feff}"]
  private static let NON_KEEP_DIACRITICS = Rx("[\\u064b-\\u064d\\u0652-\\u065f\\u0670]")
  private static let MULTI_ZWNJ = Rx("\\u200c+")
  private static let SPACE_ZWNJ = Rx("\\s+\\u200c|\\u200c\\s+")
  private static let DOTS = Rx("\\.{3,}")
  private static let DASHES = Rx("-{2,}|\\s-\\s")
  private static let ENGLISH_WORD = Rx("\\b[A-Za-z][A-Za-z0-9\\-]*\\b")

  private static let TIME_REGEX = Rx("\\b(\\d{1,2}):(\\d{2})\\b")
  private static let PERCENT_REGEX = Rx("(\\d+(?:[./٫]\\d+)?)\\s*[%٪]")
  private static let DECIMAL_REGEX = Rx("\\b(\\d+)[.٫](\\d+)\\b")
  private static let INTEGER_REGEX = Rx("\\b\\d+\\b")

  /// Common English words of a phone's screen, in Persian letters.
  public static let BUILTIN_ENGLISH_UI: [String: String] = [
    "wi-fi": "وای‌فای", "wifi": "وای‌فای", "bluetooth": "بلوتوث", "whatsapp": "واتساپ", "telegram": "تلگرام",
    "instagram": "اینستاگرام", "youtube": "یوتیوب", "chrome": "کروم", "google": "گوگل", "android": "اندروید",
    "talkback": "تاک‌بک", "settings": "تنظیمات", "battery": "باتری", "camera": "دوربین", "gallery": "گالری",
    "gmail": "جیمیل", "maps": "مپ", "gps": "جی‌پی‌اس", "vpn": "وی‌پی‌ان", "sms": "اس‌ام‌اس", "sim": "سیم‌کارت",
    "usb": "یو‌اس‌بی", "pdf": "پی‌دی‌اف", "wav": "ویو", "mp3": "ام‌پی‌تری", "ai": "اِی‌آی", "ok": "اوکی",
    "cancel": "لغو", "back": "بازگشت", "home": "خانه", "menu": "منو", "search": "جستجو", "share": "اشتراک‌گذاری",
    "copy": "کپی", "paste": "چسباندن", "play": "پخش", "pause": "توقف", "stop": "توقف", "next": "بعدی",
    "previous": "قبلی", "volume": "صدا", "mute": "بی‌صدا", "notification": "اعلان", "notifications": "اعلان‌ها",
    "download": "دانلود", "upload": "آپلود", "online": "آنلاین", "offline": "آفلاین", "button": "دکمه",
    "switch": "کلید", "checked": "انتخاب شده", "unchecked": "انتخاب نشده", "on": "روشن", "off": "خاموش",
    "tiny-ava": "تاینی آوا", "oncillaai": "آنسیلا اِی‌آی",
  ]

  private static let ONES = ["", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه"]
  private static let TEENS = ["ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده"]
  private static let TENS = ["", "ده", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"]
  private static let HUNDREDS = ["", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد"]

  public static func toAsciiDigits(_ text: String) -> String {
    text.mapChars { digitValue($0).map { Char(UInt32(0x30 + $0))! } ?? $0 }
  }

  /// Each digit by its name: for numbers too long to be a number.
  private static func digitByDigit(_ digits: String) -> String {
    digits.unicodeScalars.map { c -> String in
      let name = ONES[digitValue(c) ?? 0]
      return name.isEmpty ? "صفر" : name
    }.joined(separator: " ")
  }

  public static func intToPersian(_ n: Int64) -> String {
    if n == 0 { return "صفر" }
    if n < 0 { return "منفی " + intToPersian(-n) }
    if n >= 1_000_000_000_000 { return digitByDigit(String(n)) }
    let scales = ["", "هزار", "میلیون", "میلیارد"]
    var parts: [String] = []
    var rem = n
    var scaleIdx = 0
    while rem > 0 {
      let chunk = Int(rem % 1000)
      if chunk > 0 {
        let words = threeDigitsToPersian(chunk)
        let label = scales[scaleIdx]
        parts.append(label.isEmpty ? words : chunk == 1 && scaleIdx == 1 ? "هزار" : "\(words) \(label)")
      }
      rem /= 1000
      scaleIdx += 1
    }
    return parts.reversed().joined(separator: " و ")
  }

  private static func threeDigitsToPersian(_ num: Int) -> String {
    let h = num / 100
    let r = num % 100
    var parts: [String] = []
    if h > 0 { parts.append(HUNDREDS[h]) }
    if (10...19).contains(r) {
      parts.append(TEENS[r - 10])
    } else {
      if r / 10 > 0 { parts.append(TENS[r / 10]) }
      if r % 10 > 0 { parts.append(ONES[r % 10]) }
    }
    return parts.joined(separator: " و ")
  }

  public static func convertNumbersToPersian(_ text: String) -> String {
    var s = toAsciiDigits(text)
    // Clock time: 14:30 -> چهارده و سی دقیقه, 9:00 -> نه
    s = TIME_REGEX.replace(s) { m in
      guard let h = Int64(m.groups[1]), let min = Int64(m.groups[2]), h <= 24, min <= 59 else { return m.value }
      let hw = intToPersian(h)
      return min == 0 ? hw : "\(hw) و \(intToPersian(min)) دقیقه"
    }
    // Percentage: 85% or 85٪ -> هشتاد و پنج درصد
    s = PERCENT_REGEX.replace(s) { m in
      let numStr = m.groups[1].replace("٫", ".").replace("/", ".")
      let words: String
      if numStr.has(".") {
        let p = numStr.split(".")
        words = "\(intToPersian(Int64(p[0]) ?? 0)) ممیز \(intToPersian(Int64(p[1]) ?? 0))"
      } else {
        words = intToPersian(Int64(numStr) ?? 0)
      }
      return "\(words) درصد"
    }
    // Decimals: 3.5 -> سه ممیز پنج
    s = DECIMAL_REGEX.replace(s) { m in
      guard let a = Int64(m.groups[1]), let b = Int64(m.groups[2]) else { return m.value }
      return "\(intToPersian(a)) ممیز \(intToPersian(b))"
    }
    // Plain integers
    s = INTEGER_REGEX.replace(s) { m in
      if m.value.length <= 12, let v = Int64(m.value) { return intToPersian(v) }
      return digitByDigit(m.value)
    }
    return s
  }

  public static func normalize(_ text: String, convertNumbers: Bool = true, convertEnglishUi: Bool = true) -> String {
    if text.isBlank { return "" }
    var s = text.precomposedStringWithCanonicalMapping

    if convertEnglishUi {
      s = ENGLISH_WORD.replace(s) { m in BUILTIN_ENGLISH_UI[m.value.lowercased()] ?? m.value }
    }
    if convertNumbers { s = convertNumbersToPersian(s) }

    // Safe Arabic -> Persian character folding (preserve َ ِ ُ ّ diacritics)
    s = String(chars: s.unicodeScalars.filter { !DROP_CHARS.contains($0) }.map { CHAR_MAP[$0] ?? $0 })
    s = NON_KEEP_DIACRITICS.replace(s, "")
    s = DOTS.replace(s, "…")
    s = DASHES.replace(s, "—")
    s = MULTI_ZWNJ.replace(s, "\u{200c}")
    s = SPACE_ZWNJ.replace(s, " ")
    return Rx.spaces.replace(s, " ").trim()
  }

  public static func ensureTerminalMark(_ text: String) -> String {
    let s = text.trim()
    guard let last = s.lastChar else { return s }
    return last.isIn(".!؟?…،,;؛:") ? s : s + "."
  }
}
