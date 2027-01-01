package app.ketabgooya

import app.ketabgooya.book.Chapters
import app.ketabgooya.book.Draft
import app.ketabgooya.book.FrontMatter
import app.ketabgooya.book.Cleaner
import app.ketabgooya.book.Headings
import app.ketabgooya.book.Language
import app.ketabgooya.book.NarrowGaps
import app.ketabgooya.book.Part
import app.ketabgooya.book.SpeechText
import app.ketabgooya.book.TextFiles
import app.ketabgooya.voice.PersianTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BookTextTest {
  @Test fun footnoteMarksGoAway() {
    assertEquals("این کتاب مهم است.", SpeechText.clean("این کتاب۱ مهم (۲) است[۳]."))
    assertEquals("این واژه مهم است.", SpeechText.clean("این واژه* مهم است."))
    assertEquals("خونه\u200cی تو بود", SpeechText.clean("خونة تو بود"))
    assertEquals("دایرة المعارف", SpeechText.clean("دایرة المعارف"))
  }

  @Test fun realNumbersStay() {
    assertEquals("در سال ۱۳۵۷ بود", SpeechText.clean("در سال ۱۳۵۷ بود"))
    assertEquals("جمعیت ۱۲۵۰۰ نفر", SpeechText.clean("جمعیت ۱۲٬۵۰۰ نفر"))
    assertEquals("صفحه‌ی ۱۲ تا ۱۵", SpeechText.clean("ص. ۱۲-۱۵"))
    assertEquals("از صفحه‌ی ۵۰ به بعد", SpeechText.clean("از ص ۵۰ به بعد"))
    assertEquals("شخص ۵۰ ساله", SpeechText.clean("شخص ۵۰ ساله"))
  }

  @Test fun persianDatesAreSaid() {
    assertEquals("روز ۱۲ مرداد ۱۴۰۲ بود", SpeechText.clean("روز ۱۴۰۲/۰۵/۱۲ بود"))
    assertEquals("روز ۱۲ مرداد ۱۴۰۲ بود", SpeechText.clean("روز ۱۲/۰۵/۱۴۰۲ بود"))
  }

  @Test fun brokenVerbPrefixIsJoined() {
    assertEquals("او می\u200cرود و نمی\u200cآید", SpeechText.clean("او می رود و نمی آید"))
  }

  @Test fun numbersBecomeWords() {
    assertEquals("بیست و پنج سال", PersianTextNormalizer.normalize("۲۵ سال"))
  }

  @Test fun utterancesAreShortAndLoseNothing() {
    val text = (1..60).joinToString(" ") { "کلمه‌ی بلند شماره‌ی دیگر" + if (it % 7 == 0) "،" else "" } + "."
    val u = SpeechText.utterances(text)
    assertTrue(u.all { it.text.length <= 200 && it.text.last() in "،." })  // cut only where there is a mark
    assertEquals(text.replace(" ", ""), u.joinToString("") { it.text }.replace(" ", ""))
    assertEquals(SpeechText.PAUSE_PARAGRAPH, u.last().pauseMs)
  }

  @Test fun sentencesEndAlsoWithoutASpace() {
    fun said(s: String) = SpeechText.utterances(s).map { it.text }
    assertEquals(listOf("انتخاب دیگه ای نداری.", "تو هنوز دانشجویی.", "مدرکت رو هواست."), said("انتخاب دیگه ای نداری.تو هنوز دانشجویی.مدرکت رو هواست."))
    assertEquals(listOf("رفت؟", "گفتم نه."), said("رفت؟»گفتم نه."))
    // an ellipsis is a breath inside the utterance
    assertEquals(listOf("دلم آشوب شد... بهم خورد... از این ترس."), said("دلم آشوب شد...بهم خورد...از این ترس."))
    // single letters and numbers are left alone
    assertEquals(listOf("م.ا.به‌آذین آمد."), said("م.ا.به‌آذین آمد."))
    assertEquals(listOf("ساعت ۴.۵ بود."), said("ساعت ۴.۵ بود."))
    assertEquals(listOf("سلام"), said("_سلام"))
  }

  @Test fun lunarYears() {
    for (s in listOf("سال ۶۶۸ هـق بود", "سال ۶۶۸ ه ـق بود", "سال ۶۶۸ ه ق بود", "سال ۶۶۸ هـ.ق بود")) assertEquals("سال ۶۶۸ هجری قمری بود", SpeechText.clean(s))
    assertEquals("هق هق گریه", SpeechText.clean("هق هق گریه"))
  }

  @Test fun aHugeClauseIsCutBeforeANewThought() {
    val text = "او رفت و برگشت کنار پنجره ".repeat(40).trim()
    val u = SpeechText.utterances(text)
    assertTrue(u.size > 2 && u.drop(1).all { it.text.startsWith("و ") } && u.dropLast(1).all { it.pauseMs < 50 })
    assertEquals(text, u.joinToString(" ") { it.text })
  }

  @Test fun chaptersSplitAtHeadingsAndByLength() {
    val long = "متن ".repeat(300)
    val c = Chapters.of(listOf(Part.Title("فصل اول"), Part.Paragraph(long), Part.Title("فصل دوم"), Part.Paragraph(long)))
    assertEquals(listOf("فصل اول", "فصل دوم"), c.map { it.title })
    val big = Chapters.of(List(100) { Part.Paragraph(long) })
    assertTrue(big.size > 3)
    assertEquals("بخش ۱", big.first().title)
    assertEquals(100, big.sumOf { it.paragraphs.size })
  }

  @Test fun shortFrontMatterJoinsTheNextChapter() {
    val c = Chapters.of(listOf(Part.Title("بوف کور"), Part.Title("صادق هدایت"), Part.Paragraph("متن ".repeat(300))))
    assertEquals(1, c.size)
    assertEquals("بوف کور", c[0].title)
  }

  @Test fun txtInOldEncoding() {
    val parts = TextFiles.txt("فصل اول\nسلام دنيا".toByteArray(charset("windows-1256")))
    assertEquals(Part.Title("فصل اول"), parts[0])
    assertEquals("سلام دنيا", parts[1].text)
  }

  @Test fun htmlDropsNotesAndKeepsHeadings() {
    val parts = TextFiles.html("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.1//EN\" \"x.dtd\">\n<html><head><title>x</title></head><body><h1>فصل&nbsp;یک</h1><p>سلام<sup>1</sup> <b>دنیا</b> &amp; ما</p><aside>پانویس</aside></body></html>")
    assertEquals(listOf(Part.Title("فصل یک"), Part.Paragraph("سلام دنیا & ما")), parts)
  }

  @Test fun epubFollowsTheSpine() {
    val f = File.createTempFile("book", ".epub")
    ZipOutputStream(f.outputStream()).use { z ->
      fun add(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
      add("META-INF/container.xml", "<container><rootfiles><rootfile full-path='OEBPS/c.opf'/></rootfiles></container>")
      add("OEBPS/c.opf", "<package><manifest><item id=\"b\" href=\"two%20x.xhtml\"/><item href=\"one.xhtml\" id=\"a\"/><item id=\"n\" href=\"nav.xhtml\" properties=\"nav\"/></manifest><spine><itemref idref=\"n\"/><itemref idref=\"a\"/><itemref idref=\"b\"/></spine></package>")
      add("OEBPS/one.xhtml", "<body><p>اول</p></body>")
      add("OEBPS/two x.xhtml", "<body><p>دوم</p></body>")
      add("OEBPS/nav.xhtml", "<body><p>فهرست</p></body>")
    }
    assertEquals(listOf("اول", "دوم"), TextFiles.epub(f).map { it.text })
    assertFalse(TextFiles.isHeading("فصل بهار آمد."))
    f.delete()
  }

  @Test fun longChapterIsCutInNumberedPieces() {
    val long = "متن ".repeat(300)
    val c = Chapters.of(listOf(Part.Title("فصل اول")) + List(45) { Part.Paragraph(long) } + Part.Title("فصل دوم") + Part.Paragraph(long))
    assertEquals(listOf("فصل اول، قسمت ۱", "فصل اول، قسمت ۲", "فصل اول، قسمت ۳", "فصل دوم"), c.map { it.title })
    assertTrue(c.all { it.letters <= Chapters.MAX_CHARS })
  }

  private val persian = "باران از سر شب می‌بارید و کوچه‌های بندر خالی بود. مریم پنجره را بست و کنار چراغ نشست. نامه هنوز روی میز بود و او جرئت نمی‌کرد آن را باز کند. "
  private val english = "Mr. Jones, of the Manor Farm, had locked the hen-houses for the night, but was too drunk to remember to shut the pop-holes. "
  private val arabic = "كان الرجل العجوز يصطاد السمك وحده في قارب صغير وقد مضى عليه أربعة وثمانون يوما من غير أن يفوز بسمكة واحدة وفي الأيام الأربعين الأولى كان معه غلام "

  @Test fun onlyPersianIsPersian() {
    assertEquals(true, Language.isPersian(persian.repeat(3)))
    assertEquals(true, Language.isPersian(persian.repeat(3) + english))
    assertEquals(false, Language.isPersian(english))
    assertEquals(false, Language.isPersian(arabic.repeat(3)))
    assertEquals(null, Language.isPersian("فصل اول"))
  }

  @Test fun theOriginalBehindTheTranslationIsNotReadAloud() {
    val file = File.createTempFile("draft", ".json").apply { delete() }
    val parts = listOf(Part.Title("فصل دهم")) + List(12) { Part.Paragraph(persian.repeat(3)) } + Part.Paragraph("حیوانات از خوک به آدم نگاه کردند.") + Part.Paragraph("پدددد=ددددد=ددددددد* Chapter 9 109") + Part.Paragraph("Animal Farm") + List(12) { Part.Paragraph(english.repeat(4)) }
    for ((page, some) in parts.chunked(3).withIndex()) Draft(file).add(some, page + 1, page == parts.chunked(3).size - 1)
    val d = Draft(file)
    assertEquals(listOf("فصل دهم", Chapters.FOREIGN), d.chapters.map { it.title })
    assertEquals(listOf("فصل دهم"), d.spoken.map { it.title })
    assertEquals(14, d.spoken.single().paragraphs.size)
    file.delete()
    // a quotation changes nothing, and a whole book in English has nothing to say
    assertEquals(1, Chapters.of(List(5) { Part.Paragraph(persian.repeat(3)) } + Part.Paragraph(english.repeat(3)) + List(5) { Part.Paragraph(persian.repeat(3)) }).size)
    assertTrue(Chapters.of(listOf(Part.Title("Chapter 1")) + List(30) { Part.Paragraph(english.repeat(4)) }).none { it.persian })
  }

  @Test fun brokenHeadingsAreMended() {
    fun mend(title: String, vararg p: String) = Headings.mend(p.map { Part.Paragraph(it) }, title).map { (if (it is Part.Title) "# " else "") + it.text }
    assertEquals(listOf("# فصل هشتم", persian), mend("فصل هفتم", "فصل", "هشتم", persian))
    assertEquals(listOf("# فصل پنجم", persian, "# فصل ششم", persian), mend("فصل چهارم", "فصل", "حهم", "ب-م", persian, "فصل ش", persian))
    assertEquals(listOf("فصل", "رفت."), mend("", "فصل", "رفت."))
    assertEquals(listOf("# فصل دوم", "نه.", persian), mend("فصل اول", "فصل", "نه.", persian))
  }

  @Test fun draftGoesOnAfterAStop() {
    val long = "متن ".repeat(300)
    val parts = (1..9).flatMap { listOf(Part.Title("فصل $it"), Part.Paragraph(long), Part.Paragraph(long)) }
    val file = java.io.File.createTempFile("draft", ".json").apply { delete() }
    for ((page, some) in parts.chunked(2).withIndex()) Draft(file).add(some, page + 1, page == parts.chunked(2).size - 1)  // a new object each time
    val d = Draft(file)
    assertEquals(Chapters.of(parts), d.chapters)
    assertTrue(d.complete)
    file.delete()
  }

  @Test fun imprintPagesAreLeftOut() {
    fun page(vararg t: String) = t.map { Part.Paragraph(it) }
    val story = page("تاکسی می‌ایستد. راننده با لهجه‌ی هندی‌اش چیزی می‌گوید. متوجه منظورش نمی‌شوم. ".repeat(8))
    val pages = listOf(
      page("ناپیدایی", "امین انصاری"), page("چاپ اول: لندن ۱۳۹۵", "شابک: ۵-۳۶"),
      page("این کتاب توسط نشر نوگام به چاپ رسیده است. ".repeat(15)), page("علی", "رضا", "مریم"), story, story,
    )
    assertEquals(4, FrontMatter.end(pages, false))
    assertEquals(null, FrontMatter.end(pages.take(4), false))  // must read on
    assertEquals(0, FrontMatter.end(pages.take(4), true))  // a book of such pages only is read whole
  }

  @Test fun narrowGapsAreOpened() {
    val print = listOf("کسی که آمد، همان‌کسی است‌که رفته بود", "خانه‌ای که دید، خانه‌ای که خواست", "آن که ماند و آن که رفت", "شبی که باران بود و روزی که نبود", "وقتی که رسید و جایی که خوابید")
    assertTrue(NarrowGaps.found(print))
    assertFalse(NarrowGaps.found(print.map { it.replace("\u200cکه", " که") }))
    assertFalse(NarrowGaps.found(print.take(1)))  // too little to tell
    assertEquals("خوانندگان گرامی، لازم است که در تلاش گریز باشد", NarrowGaps.open("خوانندگان‌گرامی، لازم است‌که در تلاش‌گریز باشد"))
    assertEquals("هیچ‌گاه کوچک‌ترین مغازه‌ی کوچک بود که او را که", NarrowGaps.open("هیچ‌گاه‌کوچک‌ترین مغازه‌ی‌کوچک بودکه او راکه"))
    for (s in listOf("می‌کرد و نمی‌گفت", "تعیین‌کننده", "این‌گونه به‌گونه‌ای", "هیچ‌کس دست‌کم سرکه", "سیاست‌گذاری و سخن‌گویان")) assertEquals(s, NarrowGaps.open(s))
  }

  @Test fun aPrefaceMaySpeakOfItsEditor() {
    val preface = listOf(
      Part.Title("مقدمه‌ی چاپ دوم"),
      Part.Paragraph("طبیعی است که خامی‌های فراوان در آن بود. فرصت که پیش آمد، دست‌اندرکار پیرایش آن شدم. " + "بسیاری جاها کار از ویراستاری گذشته است و به ترجمه‌ی دوباره دست زده‌ام. به آوردن دو نمونه بسنده می‌کنم. " + "در هر دو نمونه ابتدا ترجمه‌ی قبلی می‌آید و سپس صورت اصلاح‌شده."),
    )
    val imprint = listOf(Part.Paragraph("چاپ اول: ۱۳۶۱. چاپ دوم: ۱۳۹۱. شمارگان: ۲۲۰۰ نسخه. حق چاپ محفوظ است. انتشارات نیلوفر، خیابان انقلاب، خیابان دانشگاه، تلفن: ۶۶۴۶۱۱۱۷."))
    assertEquals(1, FrontMatter.end(listOf(imprint, preface), false))
  }

  @Test fun numberedHeadingsAreKnownWithoutLayout() {
    for (t in listOf("فصل اول", "بخش ۳", "باب بیست و یکم", "فصل هفدهم", "گفتار دوم")) assertTrue(t, TextFiles.isNumberedHeading(t))
    for (t in listOf("بخش بزرگی از زندگی", "فصل اول بود", "باب میل او", "فصل")) assertFalse(t, TextFiles.isNumberedHeading(t))
  }

  @Test fun aShortFirstPageIsNotFrontMatter() {
    val page = listOf(Part.Title("فصل اول"), Part.Paragraph("باران از سر شب می‌بارید و کوچه‌های بندر خالی بود. ".repeat(3)))
    assertEquals(1, FrontMatter.end(listOf(listOf(Part.Paragraph("چراغ‌های بندر")), page), false))
  }

  @Test fun withoutHeadingsTheFirstPartsAreShort() {
    val c = Chapters.of(List(100) { Part.Paragraph("متن ".repeat(100)) })
    assertTrue(c[0].letters <= 6000 && c[1].letters in 6001..12_000 && c[2].letters > 12_000)
  }

  @Test fun misreadHeadersAreStillAlike() {
    assertTrue(Cleaner.alike("امینانصاری", "امینانصارى"))
    assertTrue(!Cleaner.alike("امینانصاری", "تاکسیمیایستد"))
    assertTrue(!Cleaner.alike("بله", "خیر"))
  }

  @Test fun listsOfSourcesAreSkipped() {
    fun heard(vararg p: Part) = Chapters.of(p.toList()).flatMap { it.paragraphs }
    val text = Part.Paragraph("در آن روزگار مردم شهر هر صبح به بازار می‌رفتند و خبرهای تازه را از هم می‌پرسیدند. ".repeat(3))
    val source = Part.Paragraph("یزدی، شرف‌الدین علی، (۱۳۳۶)، ظفرنامه، تصحیح محمد عباسی، تهران: امیرکبیر. ".repeat(3))
    val english = Part.Paragraph("Roberts, C. ed.: Syria and Iran, Three Studies in Medieval Ceramics, Oxford.")
    for (head in listOf("منابع و مآخذ", "منابع:", "۵. کتاب‌نامه", "Sources Transliteration", "References")) {
      val next = Part.Title("گفتار دوم")
      assertEquals(head, listOf(text.text.trim(), next.text, text.text.trim()), heard(text, Part.Paragraph(head), source, english, next, text))
      assertEquals(head, listOf(text.text.trim(), text.text.trim()), heard(text, Part.Title(head), source, english, text))  // the next heading was missed
    }
    val s = Part.Paragraph("منابع آب این منطقه رو به پایان است.")
    assertEquals(listOf(s.text, source.text.trim()), heard(s, source))
  }

  @Test fun captionsAreSkipped() {
    val t = listOf("تصویر ۱ نشان می‌دهد که این کاشی از آنِ قرن هفتم است.", "تصویر ۱ـ کاشی زرین فام نقش برجسته به رنگ مسی، کاشان", "(منبع: نگارنده)", "جدول ۲: شمار کتاب‌ها")
    assertEquals(t.take(1), Chapters.of(t.map(Part::Paragraph)).flatMap { it.paragraphs })
  }

  @Test fun aBareNumberIsAChapter() {
    val c = Chapters.of(listOf(Part.Title("۲۰"), Part.Paragraph("متن ".repeat(300)), Part.Title("- ۲۱ -"), Part.Paragraph("متن ".repeat(300))))
    assertEquals(listOf("فصل ۲۰", "فصل ۲۱"), c.map { it.title })
    assertEquals("فصل ۲۰", c[0].paragraphs[0])
  }

  @Test fun addressesAreNotSaid() {
    assertEquals("کانال ما را ببینید.", SpeechText.clean("کانال ما telegram.me/some_novels را ببینید."))
    assertEquals("رمان نو", SpeechText.clean("رمان نو @some_novels www.example.ir"))
  }
}
