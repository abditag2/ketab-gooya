import Foundation

/// Cover, imprint, licence, list of donors, contents: what a narrator leaves out before the book begins.
public enum FrontMatter {
  private static let LAST = 20  // never leaves out more pages than this
  private static let IMPRINT = Rx(
    "شابک|ISBN|فیپا|چاپ اول|نوبت چاپ|حق چاپ|حقوق .{0,30}محفوظ|حق .{0,12}اقتباس|تیراژ|شمارگان|ویراستار|صفحه.?آرا|حروف.?چین|طراح جلد|فهرست|" +
      "مجوز|انتشارات|نشر |https?:|www\\.|[@＠]|\\.(com|ir|org|net)\\b|PayPal|کانال تلگرام|حامیان",
    ignoreCase: true)
  private static let SENTENCE_END = Rx("[.!؟?…:]")

  /// The first page of `pages` (each its parts) that belongs to the book proper, or nil when more pages are needed to tell.
  public static func end(_ pages: [[Part]], all: Bool) -> Int? {
    if let i = pages.prefix(LAST).firstIndex(where: isBook) { return i }
    return all || pages.count >= LAST ? 0 : nil
  }

  private static func isBook(_ page: [Part]) -> Bool {
    let letters = page.reduce(0) { $0 + $1.text.length }
    let imprint = page.filter { IMPRINT.containsMatchIn($0.text) }.reduce(0) { $0 + $1.text.length }
    if imprint > letters / 5 { return false }
    if page.contains(where: { $0.isTitle && TextFiles.isHeading($0.text.trim()) }) && letters > 100 { return true }
    return letters >= 400 && page.reduce(0) { $0 + SENTENCE_END.findAll($1.text).count } >= 4
  }
}
