import Foundation

/// Writes the clean text of a book as an EPUB 3 file, with an EPUB 2 table of contents for old readers.
public enum Epub {
  private static let PIECE = Rx("^(.*) \\(([۰-۹]+)\\)$")

  /// Chapters as printed: those cut in pieces for the sake of the audio are whole again.
  public static func whole(_ chapters: [Chapter]) -> [Chapter] {
    var out: [Chapter] = []
    var piece = 0
    for c in chapters {
      let m = PIECE.matchEntire(c.title)
      let n = m.map { $0.groups[2].unicodeScalars.reduce(0) { $0 * 10 + (digitValue($1) ?? 0) } } ?? 0
      let title = m?.groups[1] ?? c.title
      if n > 1 && n == piece + 1, let last = out.last, last.title == title {
        out[out.count - 1].paragraphs += c.paragraphs
      } else {
        out.append(Chapter(n == 1 ? title : c.title, c.paragraphs))
      }
      piece = n
    }
    return out
  }

  /// The bytes of the EPUB file. `cover` is a PNG picture, or nil.
  public static func write(id: String, title: String, chapters: [Chapter], cover: Data?, now: Date = Date()) -> Data {
    var zip = Zip.Writer()
    func add(_ name: String, _ text: String) { zip.add(name, Data(text.utf8)) }
    func file(_ i: Int) -> String { "chapter-\(i + 1).xhtml" }

    let list = whole(chapters)
    let name = clean(title)
    zip.add("mimetype", Data("application/epub+zip".utf8), plain: true)  // has to be first and not compressed
    add("META-INF/container.xml", """
      <?xml version="1.0" encoding="UTF-8"?>
      <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>
      """)
    add("book/style.css", "body{line-height:1.9;margin:0 5%}p{margin:0;text-indent:1.4em;text-align:justify}h1{font-size:1.4em;text-align:center;margin:2em 0 1.5em}h1+p{text-indent:0}")
    if let cover { zip.add("book/cover.png", cover) }
    for (i, c) in list.enumerated() {
      let body = c.paragraphs.first?.take(80) == c.title ? Array(c.paragraphs.dropFirst()) : c.paragraphs
      add("book/\(file(i))", page(c.title, "<h1>\(clean(c.title))</h1>\n" + body.map { "<p>\(clean($0))</p>" }.joined(separator: "\n")))
    }
    let links = list.enumerated().map { i, c in "<li><a href=\"\(file(i))\">\(clean(c.title))</a></li>" }.joined()
    add("book/nav.xhtml", page(title, "<nav epub:type=\"toc\"><h1>فهرست</h1><ol>\(links)</ol></nav>"))
    let points = list.enumerated().map { i, c in
      "<navPoint id=\"n\(i)\" playOrder=\"\(i + 1)\"><navLabel><text>\(clean(c.title))</text></navLabel><content src=\"\(file(i))\"/></navPoint>"
    }.joined()
    add("book/toc.ncx", """
      <?xml version="1.0" encoding="UTF-8"?>
      <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head><meta name="dtb:uid" content="urn:uuid:\(id)"/></head><docTitle><text>\(name)</text></docTitle><navMap>\(points)</navMap></ncx>
      """)
    let time = ISO8601DateFormatter().string(from: now)
    let items = list.indices.map { "<item id=\"c\($0)\" href=\"\(file($0))\" media-type=\"application/xhtml+xml\"/>" }.joined()
    let refs = list.indices.map { "<itemref idref=\"c\($0)\"/>" }.joined()
    add("book/book.opf", """
      <?xml version="1.0" encoding="UTF-8"?>
      <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id" xml:lang="fa" dir="rtl"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
      <dc:identifier id="id">urn:uuid:\(id)</dc:identifier><dc:title>\(name)</dc:title><dc:language>fa</dc:language><meta property="dcterms:modified">\(time)</meta>
      """
      + (cover != nil ? "<meta name=\"cover\" content=\"cover\"/>" : "") + "</metadata><manifest>"
      + (cover != nil ? "<item id=\"cover\" href=\"cover.png\" media-type=\"image/png\" properties=\"cover-image\"/>" : "")
      + "<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>"
      + items + "</manifest><spine toc=\"ncx\" page-progression-direction=\"rtl\">" + refs + "</spine></package>")
    return zip.finish()
  }

  private static func page(_ title: String, _ body: String) -> String {
    """
    <?xml version="1.0" encoding="UTF-8"?>
    <!DOCTYPE html>
    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="fa" lang="fa" dir="rtl"><head><title>\(clean(title))</title><link rel="stylesheet" type="text/css" href="style.css"/></head>
    <body>\(body)</body></html>
    """
  }

  /// Text that is safe in XML: what a broken PDF gives may hold characters that XML forbids.
  private static func clean(_ s: String) -> String {
    var out = ""
    for c in s.unicodeScalars {
      switch c.value {
      case 0x26: out += "&amp;"
      case 0x3C: out += "&lt;"
      case 0x3E: out += "&gt;"
      case 0x22: out += "&quot;"
      case 0..<32: out += " "
      case 0xFFFE, 0xFFFF: break
      default: out.unicodeScalars.append(c)
      }
    }
    return out
  }
}
