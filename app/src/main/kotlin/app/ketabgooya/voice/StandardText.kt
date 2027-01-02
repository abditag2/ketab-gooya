package app.ketabgooya.voice

import java.text.Normalizer

/**
 * One gate for every Persian text before it is read. Whatever comes in, only the characters of [ALPHABET] come out, always written the
 * same way, and doing it twice changes nothing. Numbers, dates, times, percents and signs become words; Latin words are spelled in
 * Persian letters; half spaces, quotes and dashes have one form each. The test for it is `standard.tsv`.
 *
 * The patterns avoid `\w`, `\s`, `\d` and `\b`: Android's regex engine gives them another meaning than the one of the tests on a computer.
 */
object StandardText {
  private const val LETTERS = "ءآأؤئابپتثجچحخدذرزژسشصضطظعغفقکگلمنهوی"
  private const val SIGNS = "\u064b\u064e\u064f\u0650\u0651"  // an, a, o, e, doubled: printed ones tell how to read, so they stay
  private const val MARKS = ".،؛:!؟…«»()-"
  private const val HALF = "\u200c"
  val ALPHABET: Set<Char> = (LETTERS + SIGNS + MARKS + HALF + " ").toSet()

  private const val L = "[$LETTERS$SIGNS]"
  private const val D = "[0-9]"
  private const val ASCII = "[A-Za-z0-9_]"

  private val same: Map<Char, String> = buildMap {
    fun all(from: String, to: String) = from.forEach { put(it, to) }
    all("يىېۍێےۓ", "ی"); all("كڪګڬڭ", "ک"); all("ھہەۂةۃ", "ه"); all("إٱٲٳٵ", "ا"); all("ڤۆۇۋ", "و"); all("ڕڑ", "ر")
    all("ٶ", "ؤ"); all("ڵ", "ل"); all("ں", "ن"); all("ٹ", "ت"); all("ڈ", "د"); all("٭·", " "); all("٬,‚", "،"); all("٫۔", ".")
    all(";", "؛"); all("?⁇‽", "؟"); all("¿¡", ""); all("[{", "("); all("]}", ")"); all("‐‑‒–—―−﹘﹣－⸺", "-")
  }
  private val said = mapOf(
    '&' to "و", '+' to "به علاوه", '=' to "مساوی", '×' to "در", '÷' to "تقسیم بر", '°' to "درجه", '$' to "دلار", '€' to "یورو", '£' to "پوند",
    '½' to "نیم", '¼' to "یک چهارم", '¾' to "سه چهارم", '﷼' to "ریال", '©' to "", '®' to "", '™' to "", '№' to "شماره",
  )
  private val months = "فروردین اردیبهشت خرداد تیر مرداد شهریور مهر آبان آذر دی بهمن اسفند".split(' ')
  private val worldMonths = "ژانویه فوریه مارس آوریل مه ژوئن ژوئیه اوت سپتامبر اکتبر نوامبر دسامبر".split(' ')
  private val short = listOf(
    Regex("(?<!$L)ه ?\\. ?ش(?!$L)\\.?") to " هجری شمسی ", Regex("(?<!$L)ه ?\\. ?ق(?!$L)\\.?") to " هجری قمری ",
    Regex("(?<=$D) ?ه[ .]{0,4}ق(?!$L)\\.?") to " هجری قمری ", Regex("(?<=$D) ?ه[ .]{0,4}ش(?!$L)\\.?") to " هجری شمسی ",
    Regex("(?<!$L)ق ?\\. ?م(?!$L)\\.?") to " قبل از میلاد ", Regex("(?<!$L)ص ?\\.? ?(?=$D)") to " صفحه‌ی ",
    Regex("(?<!$L)ج ?\\. ?(?=$D)") to " جلد ", Regex("(?<!$L)دکتر ?\\.") to " دکتر ",
  )

  private val names = ('A'..'Z').zip("اِی بی سی دی ای اف جی اِچ آی جِی کِی اِل اِم اِن اُ پی کیو آر اِس تی یو وی دبلیو ایکس وای زِد".split(' ')).toMap()
  private val known = pairs(
    "wi-fi=وای~فای wifi=وای~فای bluetooth=بلوتوث whatsapp=واتساپ telegram=تلگرام instagram=اینستاگرام youtube=یوتیوب facebook=فیسبوک twitter=توییتر " +
      "google=گوگل android=اندروید iphone=آیفون windows=ویندوز microsoft=مایکروسافت apple=اپل email=ایمیل e-mail=ایمیل gmail=جیمیل internet=اینترنت " +
      "online=آنلاین offline=آفلاین laptop=لپ~تاپ mobile=موبایل sms=اس~ام~اس ok=اوکی okay=اوکی mp3=ام~پی~تری the=دِ and=اَند of=آو vs=در~برابر " +
      "km=کیلومتر kg=کیلوگرم cm=سانتی~متر mm=میلی~متر mr=مستر mrs=میسیز dr=دکتر",
  ).toMap()
  private val sounds = pairs(
    "tion=شن sion=ژن ough=او eigh=ای sch=ش tch=چ sh=ش ch=چ ph=ف th=ت kh=خ gh=ق zh=ژ ck=ک qu=کو oo=و ou=و ee=ی ea=ی ie=ی ai=ی ay=ی ey=ی oa=و ow=او au=او aw=او " +
      "a=ا b=ب c=ک d=د e= f=ف g=گ h=ه i=ی j=ج k=ک l=ل m=م n=ن o=و p=پ q=ک r=ر s=س t=ت u=و v=و w=و x=کس y=ی z=ز",
  )

  private fun pairs(s: String) = s.split(' ').map { it.substringBefore('=') to it.substringAfter('=').replace("~", HALF) }

  private val url = Regex(
    "(?:https?://|www\\.)[^ ]+|(?<!$ASCII)$ASCII[A-Za-z0-9_-]*(?:\\.[A-Za-z0-9_-]+)*\\.(?:com|ir|org|net|me)(?!$ASCII)[^ ]*|[^ ]+@[^ ]+\\.$ASCII+|[@＠]$ASCII+",
    RegexOption.IGNORE_CASE,
  )
  private val raised = Regex("[⁰¹²³⁴-⁹₀-₉]")  // footnote marks
  private val wide = Regex("[\\u00a0\\u1680\\u2000-\\u200a\\u202f\\u205f\\u3000\\t\\r\\n\\u000b\\u000c\\u2028\\u2029]+")
  private val softHyphen = Regex("[\\u00ac\\u00ad](?=[\\p{L}\\p{N}_])")  // stands for the half space in many old Word files
  private val unseen = Regex("[\\u0640\\u200b\\u200d-\\u200f\\u202a-\\u202e\\u2060-\\u2069\\ufeff]")
  private val added = Regex("\\[ ?(?=[^\\[\\]]*$L)([^\\[\\]()«».!؟؛:]{1,40}?) ?\\]")  // `جز او [کسی] آن را`: a word that the translator has added is read with the others
  private val oldT = Regex("(?<=ا)ة|(?<=(?:صل|زک|حی|مشک))وة")  // ولاة, زکوة: a t, not the silent ه of `خانة تو`
  private val stops = listOf(  // the hamza that many books leave out: without it مومن is read movmen
    Regex("(?<!$L)((?:نا|امیرال|ام$HALF?ال|ال)?م)و(?=من(?!ت)|دب|ثر|سس|لف|کد|نث|خر(?!ما)|ذن|ید|انست)") to "$1ؤ",
    Regex("(?<!$L)((?:نا)?مس|ش)وو(?=ل|ن(?:ات)?(?!$L))|(?<!$L)(م?ر)[وؤ]و(?=[سف](?!$L))") to "$1$2ئو", Regex("(?<!$L)روسای(?!$L)") to "رؤسای",
    Regex("(?<!$L)مؤاخذه") to "مواخذه",  // the one that the reader knows only without
  )
  private val oldYe = Regex("ة(?:\\u0654|(?= (?!ال)))")  // `خونة تو`, as old books print `خونه‌ی تو`; not `دایرة المعارف`
  private val arabicT = Regex("ة(?= ?ال)")
  private val heYe = Regex("[ۀۂ]|[هەہھ]\\u0654")
  private val yeHamza = Regex("[یىي]\\u0654")
  private val thousands = Regex("(?<=$D)[٬,،](?=$D{3}(?!$D))")
  private val quotes = Regex("[“”„‟\"＂❝❞〝〞]")
  private val apostrophe = Regex("(?<=[A-Za-z])[’](?=[A-Za-z])")
  private val note = Regex(" ?[(\\[] ?(?:$D{1,3}|\\*+) ?[)\\]]|(?<=$L)(?:$D{1,2}|\\*+)(?=[ .،؛:!؟»)]|$)")  // (1), [12], کتاب۳
  private val date = Regex("(?<![0-9/])([0-9]{1,4}) ?/ ?([0-9]{1,2}) ?/ ?([0-9]{1,4})(?![0-9/])")
  private val time = Regex("(?<!$D)($D{1,2}):($D{2})(?!$D)")
  private val range = Regex("(?<=$D) ?- ?(?=$D)")
  private val percent = Regex(" *[%٪]")
  private val nth = Regex("($D+) ?$HALF?(?:- ?)?(ا?مین|ا?م)(?!$L)")
  private val part = Regex("(?<!$D)($D{1,12})[./]($D{1,6})(?!$D)")
  private val latin = Regex("[A-Za-z][A-Za-z']*(?:-[A-Za-z]+)*[0-9]*")
  private val minus = Regex("(?<![${LETTERS}0-9)]) *-(?=$D)")
  private val whole = Regex("$D+")
  private val longDash = Regex("(?<=[\\u0620-\\u06d3\\u064b-\\u0652»)])[–—―⸺]+(?=[\\u0620-\\u06d3«(])")  // `چهارم–پنجم`; the short one is a hyphen: علمی-تخیلی
  private val dash = Regex("(?<= |^)ـ+|ـ+(?= |$)|(?<=[اآأإءدذرزژوؤة»)0-9])ـ+")  // `بود ـ مثلا`, `بودـمثلا`: the long dash of print; after the other letters it only stretches a word
  private val stretched = Regex("([$LETTERS])\\1\\1+")  // سلاااام
  private val looseSigns = Regex("(?<![$LETTERS])[$SIGNS]+|(?<=[$SIGNS]{2})[$SIGNS]+")
  private val halves = Regex("$HALF+")
  private val halfAfterMark = Regex("(?<=[.،؛:!؟…«»()\\-])$HALF+")
  private val looseHalf = Regex("$HALF*(?:(?<![$LETTERS$SIGNS$HALF])$HALF|$HALF(?![$LETTERS$HALF]))$HALF*")

  private fun figures(s: String) = s.map { PersianTextNormalizer.intToPersian((it - '0').toLong()) }.joinToString(" ")

  /** A number that begins with 0 (a telephone) or is very long is said figure by figure. */
  private fun number(s: String) = if (s.length > 12 || s.length > 1 && s[0] == '0') figures(s) else PersianTextNormalizer.intToPersian(s.toLong())

  private fun date(m: MatchResult): String {
    val (a, b, c) = m.destructured
    val month = b.toInt()
    val (year, day) = if (c.length == 4) c.toInt() to a.toInt() else a.toInt() to c.toInt()
    if (month !in 1..12 || day !in 1..31) return " $a $month $c "
    return " $day ${(if (year in 1501..2199) worldMonths else months)[month - 1]} $year "
  }

  private fun time(m: MatchResult): String {
    val (h, min) = m.destructured.toList().map { it.toLong() }
    if (h > 24 || min > 59) return " ${m.value} "
    val hour = PersianTextNormalizer.intToPersian(h)
    return if (min == 0L) " $hour " else " $hour و ${PersianTextNormalizer.intToPersian(min)} دقیقه "
  }

  private fun nth(m: MatchResult): String {
    val w = if (m.groupValues[1].length <= 12) PersianTextNormalizer.intToPersian(m.groupValues[1].toLong()) else figures(m.groupValues[1])
    val said = if (w.endsWith("سه")) w.dropLast(2) + "سوم" else w + if (w.endsWith("ی")) HALF + "ام" else "م"
    return " $said${if (m.groupValues[2].endsWith("ین")) "ین" else ""} "
  }

  private fun part(m: MatchResult): String {
    val (a, b) = m.destructured
    val zeros = minOf(b.length - b.trimStart('0').length, b.length - 1)
    return " ${number(a)} ممیز ${"صفر ".repeat(zeros)}${PersianTextNormalizer.intToPersian(b.toLong())} "
  }

  private fun latin(m: MatchResult): String {
    known[m.value.lowercase()]?.let { return " $it " }
    val written = m.value.trimEnd { it in '0'..'9' }
    val figures = m.value.drop(written.length)
    if (written.length == 1 || written.length <= 5 && written.none { it in 'a'..'z' })  // letter by letter: GPS
      return " ${written.uppercase().mapNotNull(names::get).joinToString(HALF)} $figures "
    var w = written.lowercase().filter { it in 'a'..'z' }.replace(Regex("(.)\\1"), "$1").replace(Regex("c(?=[eiy])"), "s")
    if (w.length > 3) w = w.removeSuffix("e")
    val out = StringBuilder()
    while (w.isNotEmpty()) {
      val (a, b) = sounds.first { w.startsWith(it.first) }
      out.append(b.ifEmpty { if (out.isEmpty()) "ا" else "" })
      w = w.drop(a.length)
    }
    val open = out.isNotEmpty() && out[0] in "وی" && written[0].lowercaseChar() in "iuoe"
    return " ${if (open) "ا" else ""}$out $figures "
  }

  private const val TENS = "بیست|سی|چهل|پنجاه|شصت|هفتاد|هشتاد|نود|صد|دویست|سیصد|چهارصد|پانصد|ششصد|هفتصد|هشتصد|نهصد|هزار|میلیون"
  private const val ONES = "یک|دو|سه|سو|چهار|پنج|شش|هفت|هشت|نه|ده|یازده|دوازده|سیزده|چهارده|پانزده|شانزده|هفده|هجده|نوزده|نیم"

  private val tidying = listOf(
    Regex("\\( ?ع ?\\)") to " علیه السلام ", Regex("\\( ?ص ?\\)") to " صلی الله علیه و آله ",
    Regex("^[ \\-]+(?=$L|«)") to "",  // `ـ سلام`, `- سلام` in the talk of novels
    Regex(" -+ *|-{2,}| *-+ ") to "، ", Regex("(?<=[:؛«(]) ?،") to "",  // the voice has hardly met dashes
    Regex("(?<=[$LETTERS])-(?=[$LETTERS])") to HALF,  // a hyphen inside a word: علمی-تخیلی
    Regex("([«(]) +") to "$1", Regex(" +([.،؛:!؟…»)])") to "$1",
    Regex("\\.{2,}|…[.…]+") to "…", Regex("[!؟]*؟[!؟]*") to "؟", Regex("([.،؛:!])\\1+") to "$1",
    Regex("[،؛:]+(?=[.!؟…])|(?<=[.!؟…])[،؛:]+") to "", Regex("[«(][ .،؛:…\\-]*[»)]") to " ",
    Regex("(?<![$LETTERS$SIGNS$HALF])و ?،") to "و",  // «و، بر این اساس، …» is said in one go
    Regex("([.،؛:!؟…»)])(?=[$LETTERS«(])") to "$1 ", Regex("(?<=[$LETTERS$SIGNS])([«(])") to " $1",
    Regex("(?<![$LETTERS$SIGNS$HALF])(ن?می)[ $HALF]+(?=$L)") to "$1$HALF",
    Regex("(?<![$LETTERS$SIGNS])($TENS)(?:${HALF}و$HALF?|و$HALF)(?=(?:$TENS|$ONES)(?:م|مین)?(?![$LETTERS$SIGNS]))") to "$1 و ",  // سی‌ونه‌ساله: the reader knows numbers word by word
    Regex(" {2,}") to " ",
  )
  private val opening = Regex("^[ .،؛:»)\\-]+(?=[^ ])")

  /** Signs and spaces in their places. */
  private fun tidy(text: String): String {
    var s = text
    for ((pattern, to) in tidying) s = pattern.replace(s, to)
    s = s.trim()
    return if (s.any { it in LETTERS }) opening.replace(s, "") else ""
  }

  fun of(text: String): String {
    var s = longDash.replace(url.replace(wide.replace(text, " "), " "), " - ")
    s = raised.replace(s, "")
    s = buildString { for (c in s) said[c].let { if (it == null) append(c) else append(" $it ") } }  // before NFKC, which would take ½ apart
    s = Normalizer.normalize(s.replace('…', '\ue000'), Normalizer.Form.NFKC).replace('\ue000', '…')
    s = PersianTextNormalizer.toAsciiDigits(s)
    s = wide.replace(s, " ")
    s = softHyphen.replace(s, HALF)
    s = dash.replace(s, " - ")
    s = unseen.replace(s, "")
    s = added.replace(s, "$1")
    s = oldT.replace(s) { if (it.value == "ة") "ت" else "ات" }
    s = oldYe.replace(s, "ه${HALF}ی")
    s = arabicT.replace(s, "ت")
    s = heYe.replace(s, "ه${HALF}ی")
    s = yeHamza.replace(s, "ئ")
    s = thousands.replace(s, "")
    s = buildString { for (c in s) append(same[c] ?: c) }
    var turn = 0
    s = quotes.replace(s) {  // opened and closed by turns where the sign itself does not tell
      turn++
      if (it.value[0] in "“„❝〝") "«" else if (it.value[0] in "”❞〞") "»" else if (turn % 2 == 1) "«" else "»"
    }
    s = apostrophe.replace(s, "'")
    for ((pattern, words) in short) s = pattern.replace(s, words)
    s = note.replace(s, "")
    s = date.replace(s, ::date)
    s = time.replace(s, ::time)
    s = range.replace(s, " تا ")
    s = percent.replace(s, " درصد ")
    s = nth.replace(s, ::nth)
    s = part.replace(s, ::part)
    s = latin.replace(s, ::latin)
    s = minus.replace(s, " منفی ")
    s = whole.replace(s) { " ${number(it.value)} " }
    s = buildString {
      s.codePoints().forEach { c ->
        if (c < 0x10000 && c.toChar() in ALPHABET) append(c.toChar())
        else if (c != 0x640 && c !in QUIET && Character.getType(c).toByte() !in SILENT) append(' ')
      }
    }
    s = stretched.replace(s, "$1")
    s = looseSigns.replace(s, "")
    s = halfAfterMark.replace(halves.replace(s, HALF), " ")
    s = looseHalf.replace(s, "")
    for ((pattern, to) in stops) s = pattern.replace(s, to)
    while (true) {  // one correction can open the way to the next
      val t = tidy(s)
      if (t == s) return s
      s = t
    }
  }

  private val QUIET = "'‘’`´".map { it.code }.toSet()
  private val SILENT = setOf(Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT, Character.CONTROL)  // marks nobody reads
}
