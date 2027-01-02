package app.ketabgooya.book

/** Cover, imprint, licence, list of donors, contents: what a narrator leaves out before the book begins. */
object FrontMatter {
  private const val LAST = 20  // never leaves out more pages than this
  private val IMPRINT = Regex(
    "شابک|ISBN|فیپا|چاپ اول|نوبت چاپ|حق چاپ|حقوق .{0,30}محفوظ|حق .{0,12}اقتباس|تیراژ|شمارگان|ویراستار|صفحه.?آرا|حروف.?چین|طراح جلد|فهرست|" +
      "مجوز|انتشارات|نشر |https?:|www\\.|[@＠]|\\.(com|ir|org|net)\\b|PayPal|کانال تلگرام|حامیان",
    RegexOption.IGNORE_CASE,
  )
  private val SENTENCE_END = Regex("[.!؟?…:]")
  private const val FAR_APART = 120  // letters for each word of an imprint; a preface that speaks of its editor once has more

  /** The first page of [pages] (each its parts) that belongs to the book proper, or null when more pages are needed to tell. */
  fun end(pages: List<List<Part>>, all: Boolean): Int? {
    val i = pages.take(LAST).indexOfFirst(::isBook)
    return if (i >= 0) i else if (all || pages.size >= LAST) 0 else null
  }

  private fun isBook(page: List<Part>): Boolean {
    val letters = page.sumOf { it.text.length }
    val imprint = page.filter { IMPRINT.findAll(it.text).count() * FAR_APART >= it.text.length }.sumOf { it.text.length }
    if (imprint > letters / 5) return false
    if (page.any { it is Part.Title && TextFiles.isHeading(it.text.trim()) } && letters > 100) return true
    return letters >= 400 && page.sumOf { SENTENCE_END.findAll(it.text).count() } >= 4
  }
}
