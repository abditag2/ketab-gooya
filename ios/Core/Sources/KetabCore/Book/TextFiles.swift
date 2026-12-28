import Foundation

/// Plain text and EPUB books. PDFs are read from their pages.
public enum TextFiles {
  private static let MAX_ENTRY = 20 * 1024 * 1024  // one EPUB page; a bigger one is broken or hostile
  private static let BLANK_LINE = Rx("\\n\\s*\\n")

  public static func txt(_ bytes: Data) -> [Part] {
    let text = decode(bytes).replace("\r\n", "\n").replace("\r", "\n")
    let lines = text.split("\n").map { $0.trim() }
    // a file with blank lines uses them between paragraphs and wraps lines inside; without them each line is one
    let blocks = lines.filter(\.isEmpty).count > lines.count / 20 ? BLANK_LINE.split(text).map { $0.replace("\n", " ").trim() } : lines
    return blocks.filter { !$0.isEmpty }.map { isHeading($0) ? .title($0) : .paragraph($0) }
  }

  private static let HEADING = Rx("^(فصل|بخش|باب|گفتار|مقدمه|پیشگفتار|دیباچه|chapter|part|prologue|epilogue)(\\s|$|:)", ignoreCase: true)

  public static func isHeading(_ s: String) -> Bool {
    guard let last = s.lastChar else { return false }
    return s.length <= 60 && HEADING.containsMatchIn(s) && !last.isIn(".،؛!؟?")
  }

  private static let NUMBERED = Rx(
    "(فصل|بخش|باب|گفتار|قسمت)[\\s\u{200c}]+([0-9۰-۹٠-٩]{1,3}|یک|دو|سه|چهار|پنج|شش|هفت|هشت|نه|ده|اول|نخست|یکم|آخر|" +
      "((بیست|سی|چهل|پنجاه) و )?(یکم|دوم|سوم|چهارم|پنجم|ششم|هفتم|هشتم|نهم)|(یاز|دواز|سیز|چهار|پانز|شانز|هف|هج|نوز)?دهم|بیستم|سی[\u{200c} ]?ام|چهلم|پنجاهم)")

  /// A line that can only be a chapter's heading, even on a printed page whose layout does not show it.
  public static func isNumberedHeading(_ s: String) -> Bool { NUMBERED.matches(s.trim()) }

  /// Old Persian and Arabic text files.
  static let windows1256 = String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(CFStringEncoding(CFStringEncodings.windowsArabic.rawValue)))

  public static func decode(_ bytes: Data) -> String {
    let b = [UInt8](bytes.prefix(2))
    if b == [0xFF, 0xFE] { return String(data: bytes.dropFirst(2), encoding: .utf16LittleEndian) ?? "" }
    if b == [0xFE, 0xFF] { return String(data: bytes.dropFirst(2), encoding: .utf16BigEndian) ?? "" }
    if let s = String(data: bytes, encoding: .utf8) { return s.removePrefix("\u{FEFF}") }
    return String(data: bytes, encoding: windows1256) ?? String(data: bytes, encoding: .isoLatin1) ?? ""
  }

  private static let FULL_PATH = Rx("full-path\\s*=\\s*[\"']([^\"']+)")
  private static let ITEM = Rx("<(?:\\w+:)?item\\s[^>]*>")
  private static let ITEMREF = Rx("<(?:\\w+:)?itemref\\s[^>]*>")

  public static func epub(_ file: URL) throws -> [Part] {
    let zip = try Zip.Reader(file)
    func read(_ name: String) throws -> String? { try zip.read(name, limit: MAX_ENTRY).map(decode) }
    guard let container = try read("META-INF/container.xml") else { throw Failure("not an EPUB") }
    guard let opfPath = FULL_PATH.find(container)?.groups[1], let opf = try read(opfPath) else { throw Failure("EPUB without a package file") }
    let base = opfPath.substringBeforeLast("/", "")
    var items: [String: String] = [:]
    for m in ITEM.findAll(opf) { if let id = attribute(m.value, "id") { items[id] = m.value } }
    let spine = ITEMREF.findAll(opf).filter { attribute($0.value, "linear") != "no" }.compactMap { m in attribute(m.value, "idref").flatMap { items[$0] } }
    var parts: [Part] = []
    for item in spine where !(attribute(item, "properties") ?? "").split(" ").contains("nav") {
      guard let href = attribute(item, "href"), let page = try read(resolve(base, href)) else { continue }
      parts += html(page)
    }
    return parts
  }

  private static func attribute(_ tag: String, _ name: String) -> String? {
    Rx("\\s\(name)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").find(tag).map { entities($0.groups[1].isEmpty ? $0.groups[2] : $0.groups[1]) }
  }

  private static func resolve(_ base: String, _ href: String) -> String {
    let raw = href.substringBefore("#")
    let path = raw.removingPercentEncoding ?? raw
    var out: [String] = []
    for s in (base.isEmpty ? path : "\(base)/\(path)").split("/") {
      switch s {
      case "", ".": break
      case "..": if !out.isEmpty { out.removeLast() }
      default: out.append(s)
      }
    }
    return out.joined(separator: "/")
  }

  private static let SKIPPED = Rx("(?is)<!--.*?-->|<\\?.*?\\?>|<![a-z][^>]*>|<(head|script|style|sup|aside|nav|table)\\b[^>]*>.*?</\\1\\s*>")
  private static let TAG = Rx("<(/?)([A-Za-z][A-Za-z0-9:]*)[^>]*>")
  private static let BLOCKS: Set<String> = ["p", "div", "li", "blockquote", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6", "tr", "body", "dd", "dt"]
  private static let HTML_SPACE = Rx("[\\s\\u00a0]+")

  /// The paragraphs and headings of an XHTML page. Notes (`aside`, `sup`) and tables are left out.
  public static func html(_ source: String) -> [Part] {
    let s = SKIPPED.replace(source, " ")
    var out: [Part] = []
    var text = ""
    var heading = false

    func flush() {
      let t = HTML_SPACE.replace(entities(text), " ").trim()
      if !t.isEmpty { out.append(heading || isHeading(t) ? .title(t) : .paragraph(t)) }
      text = ""
    }
    var at = 0
    for m in TAG.findAll(s) {
      text += s.sub(at, m.range.lowerBound)
      at = m.range.upperBound
      let name = m.groups[2].lowercased()
      if name == "br" { text += " " }
      if BLOCKS.contains(name) {
        flush()
        heading = m.groups[1].isEmpty && ["h1", "h2", "h3"].contains(name)
      }
    }
    text += s.drop(at)
    flush()
    return out
  }

  private static let ENTITY = Rx("&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|[A-Za-z]{2,8});")
  private static let NAMED: [String: String] = [
    "amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " ", "zwnj": "\u{200c}", "zwj": "\u{200d}",
    "laquo": "«", "raquo": "»", "ndash": "–", "mdash": "—", "hellip": "…", "lsquo": "‘", "rsquo": "’",
    "ldquo": "“", "rdquo": "”", "shy": "", "rlm": "", "lrm": "",
  ]

  public static func entities(_ s: String) -> String {
    ENTITY.replace(s) { m in
      let e = m.groups[1]
      let code = e.startsWith("#x") ? UInt32(e.drop(2), radix: 16) : e.startsWith("#") ? UInt32(e.drop(1)) : nil
      guard let code else { return NAMED[e] ?? m.value }
      return Char(code).map { String($0) } ?? ""
    }
  }
}
