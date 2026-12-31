package app.ketabgooya.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.ketabgooya.Book
import app.ketabgooya.Library
import app.ketabgooya.Maker
import app.ketabgooya.Player
import app.ketabgooya.Power
import app.ketabgooya.Stage
import app.ketabgooya.TextFirst
import app.ketabgooya.book.SpeechText.persianDigits
import app.ketabgooya.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Sheet { TEXT, CHAPTERS, SPEED, SLEEP, SAVE, REMAKE, RENAME, DELETE }

private enum class Save(val title: String) { ALL("همه با هم: فصل‌ها و متن کتاب (EPUB)"), ONE("فقط صدا، در یک فایل"), CHAPTERS("فقط صدا، هر فصل در یک فایل") }

/** The player of one book. While its first chapter is being made it says so instead. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookScreen(library: Library, player: Player, id: String, snackbar: SnackbarHostState, onBack: () -> Unit) {
  val books by library.books.collectAsState()
  val book = books.find { it.id == id } ?: return
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var menu by remember { mutableStateOf(false) }
  var sheet by remember { mutableStateOf<Sheet?>(null) }
  val close = { sheet = null }
  val words by context.words.of(id).collectAsState()
  var asking by rememberSaveable { mutableStateOf(false) }

  /** An EPUB file in the phone's Download folder; if the book is not read to the end yet, that comes first. */
  fun saveText() {
    scope.launch {
      val saved = runCatching { withContext(Dispatchers.IO) { library.saveEpub(book) } }.onFailure { android.util.Log.e("KetabGooya", "epub", it) }
      val uri = saved.getOrNull()
      if (saved.isFailure) snackbar.showSnackbar(saved.exceptionOrNull()!!.message?.takeIf { m -> m.any { it in 'آ'..'ی' } } ?: "ذخیره نشد. شاید گوشی جای خالی ندارد.")
      else if (uri == null) Maker.wantText(context, id)
      else if (snackbar.showSnackbar("در پوشه‌ی Download گوشی ذخیره شد.", "باز کردن", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) context.startActivity(Maker.epubIntent(uri))
    }
  }

  if (asking) return AskScreen(book) { asking = false }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {},
        navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } },
        actions = {
          IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "گزینه‌ها") }
          DropdownMenu(menu, { menu = false }) {
            @Composable fun item(text: String, then: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; then() })
            if (book.ready.isNotEmpty()) item("ذخیره در گوشی") { sheet = Sheet.SAVE }
            item("گرفتن متن کتاب (EPUB)") { saveText() }
            if (words.asked.isNotEmpty()) item("تلفظ کلمه‌های کمیاب") { asking = true }
            item("ساختن دوباره") { sheet = Sheet.REMAKE }
            item("تغییر نام") { sheet = Sheet.RENAME }
            if (book.working) item("توقف ساخت") { Maker.stop(context, id) }
            item("حذف کتاب") { sheet = Sheet.DELETE }
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
      val letters = LocalDensity.current.fontScale.coerceIn(1f, 2f)
      val cover = (maxHeight - 400.dp * letters).coerceIn(96.dp, 300.dp)  // the cover gives way to the buttons
      Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
      ) {
        Cover(book.title, Modifier.height(cover))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(book.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
          if (book.ready.isNotEmpty()) {
            val place = if (player.bookId == id) player.chapter else player.places[id]?.takeIf { !it.finished }?.chapter ?: 0
            Text(
              book.chapters.getOrNull(place)?.title.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
          }
        }
        val holds = Power.holds(book)
        if (holds) {
          Text("منتظر شارژر. گوشی را که به شارژ بزنید، ساختن کتاب خودش شروع می‌شود.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
          OutlinedButton({ Power.allow(context.applicationContext, id) }) { Text("همین حالا بساز") }
        }
        if (holds && book.ready.isEmpty()) Unit
        else if (book.ready.isEmpty()) Making(book, onStart = { Maker.start(context, id) }, onText = ::saveText)
        else Controls(book, player, onSheet = { sheet = it })
        AskCard(book) { asking = true }
      }
    }
  }

  if (Power.ask == id && Power.holds(book)) AlertDialog(
    { Power.ask = null }, title = { Text("گوشی به شارژ وصل نیست") },
    text = { Text("ساختن کتاب صوتی طول می‌کشد و باتری زیادی مصرف می‌کند. اگر صبر کنید، هر وقت گوشی را به شارژ بزنید خودش شروع می‌شود، حتی اگر برنامه بسته باشد.") },
    confirmButton = { Button({ Power.ask = null }) { Text("صبر می‌کنم") } },
    dismissButton = { TextButton({ Power.ask = null; Power.allow(context.applicationContext, id) }) { Text("همین حالا بساز") } },
  )

  when (sheet) {
    Sheet.TEXT -> TextScreen(book, player, library, close)
    Sheet.CHAPTERS -> ModalBottomSheet(close) { ChapterList(book, player) { player.open(id, it); close() } }
    Sheet.SPEED -> ModalBottomSheet(close) {
      Choices("سرعت خواندن", listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), player.speed, { speedName(it) }) { player.changeSpeed(it); close() }
    }
    Sheet.SLEEP -> ModalBottomSheet(close) {
      Choices("تایمر خواب", listOf(0, 15, 30, 60, Player.END_OF_CHAPTER), player.sleep, ::sleepName) { player.sleep(it); close() }
    }
    Sheet.SAVE -> ModalBottomSheet(close) {
      Choices("ذخیره در گوشی", Save.entries, null, { it.title }) { how ->
        close()
        scope.launch {
          val message = runCatching { withContext(Dispatchers.IO) { if (how == Save.ALL) library.exportAll(book) else library.export(book, how == Save.ONE) } }.onFailure { android.util.Log.e("KetabGooya", "save", it) }
            .fold({ if (how == Save.ALL) "در پوشه‌ی Download گوشی ذخیره شد." else "در پوشه‌ی Music گوشی ذخیره شد." }, { "ذخیره نشد. شاید گوشی جای خالی ندارد." })
          snackbar.showSnackbar(message)
        }
      }
      if (book.stage != Stage.DONE) Text("هنوز همه‌ی کتاب ساخته نشده؛ فقط فصل‌های آماده ذخیره می‌شوند.", Modifier.padding(24.dp, 0.dp, 24.dp, 24.dp), style = MaterialTheme.typography.bodySmall)
    }
    Sheet.REMAKE -> AlertDialog(
      close, title = { Text("کتاب دوباره ساخته شود؟") }, text = { Text("صدای قبلی پاک می‌شود و کتاب با تلفظ‌های اصلاح‌شده از اول خوانده می‌شود.") },
      confirmButton = { TextButton({ close(); player.forget(id); library.remake(id); Maker.start(context, id) }) { Text("بساز") } },
      dismissButton = { TextButton(close) { Text("نه") } },
    )
    Sheet.RENAME -> {
      var name by remember { mutableStateOf(book.title) }
      AlertDialog(
        close, title = { Text("نام کتاب") }, text = { OutlinedTextField(name, { name = it.take(120) }, singleLine = true) },
        confirmButton = { TextButton({ close(); library.update(id) { it.copy(title = name.trim()) } }, enabled = name.isNotBlank()) { Text("ذخیره") } },
        dismissButton = { TextButton(close) { Text("نه") } },
      )
    }
    Sheet.DELETE -> AlertDialog(
      close, title = { Text("این کتاب حذف شود؟") }, text = { Text("صدایی که ساخته شده هم پاک می‌شود.") },
      confirmButton = { TextButton({ close(); onBack(); player.forget(id); library.delete(id) }) { Text("حذف", color = MaterialTheme.colorScheme.error) } },
      dismissButton = { TextButton(close) { Text("نه") } },
    )
    null -> {}
  }
}

/** How long making this book will still take, once that is known. */
private fun left(book: Book) = if (book.stage == Stage.MAKING) Maker.left?.let(Maker::about) else null

@Composable
private fun Making(book: Book, onStart: () -> Unit, onText: () -> Unit) {
  if (book.working && book.textFirst != TextFirst.NO) {
    Bar(book.progress, MaterialTheme.colorScheme.secondary)
    Text(READING, textAlign = TextAlign.Center)
  } else if (book.working) {
    Bar(book.progress, MaterialTheme.colorScheme.secondary)
    Text(if (book.stage == Stage.WAITING) "در نوبت ساخت" else "فصل اول در حال ساخت است", fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    Text(
      "به‌محض این‌که آماده شد می‌توانید گوش کنید." + left(book)?.let { "\nهمه‌ی کتاب $it دیگر آماده است." }.orEmpty(),
      textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      "ساختن یک کتاب چند ساعت طول می‌کشد، چون همه چیز روی گوشی خودتان انجام می‌شود و بی‌اجازه‌ی شما هیچ چیز از گوشی بیرون نمی‌رود. بهترین وقتش شب است: گوشی را به شارژ بزنید و بخوابید. فقط برنامه را نبندید.",
      textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  } else {
    if (book.stage == Stage.FAILED) Text(book.error, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
    if (book.error == Library.NOT_PERSIAN) Button(onText, contentPadding = PaddingValues(32.dp, 14.dp)) { Text("گرفتن متن کتاب (EPUB)") }
    else Button(onStart, contentPadding = PaddingValues(32.dp, 14.dp)) { Text(if (book.stage == Stage.FAILED) "دوباره امتحان کن" else "ساختن کتاب صوتی") }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(book: Book, player: Player, onSheet: (Sheet) -> Unit) {
  val context = LocalContext.current
  val here = player.bookId == book.id
  val place = player.places[book.id]?.takeIf { !it.finished }
  val chapter = if (here) player.chapter else place?.chapter ?: 0
  val length = if (here && player.duration > 0) player.duration else ((book.chapters.getOrNull(chapter)?.seconds ?: 0.0) * 1000).toInt()
  val at = if (here) player.position else place?.ms ?: 0
  var dragged by remember { mutableStateOf<Float?>(null) }

  // like the tape it stands for, time runs left to right in every language
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Column(Modifier.widthIn(max = 520.dp)) {
      Slider(
        dragged ?: at.toFloat(), { dragged = it }, Modifier.semantics { contentDescription = "جای پخش" }, enabled = here, valueRange = 0f..maxOf(1f, length.toFloat()),
        onValueChangeFinished = { dragged?.let { player.seek(it.toInt()) }; dragged = null },
        track = { SliderDefaults.Track(it, Modifier.height(6.dp), drawStopIndicator = null, thumbTrackGapSize = 0.dp, colors = colors()) },
        thumb = { SliderDefaults.Thumb(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, thumbSize = androidx.compose.ui.unit.DpSize(20.dp, 20.dp), colors = colors()) },
        colors = colors(),
      )
      Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        val shown = dragged?.toInt() ?: at
        Text(clock(shown), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(clock(length), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Spacer(Modifier.height(8.dp))
      Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        IconButton({ player.back() }, Modifier.size(64.dp), enabled = here) { Icon(Icons.Default.Replay10, "۱۰ ثانیه عقب", Modifier.size(40.dp)) }
        val on = here && player.playing
        FilledIconButton({ player.toggle(book.id) }, Modifier.size(80.dp)) {
          Icon(if (on) Icons.Default.Pause else Icons.Default.PlayArrow, if (on) "مکث" else "پخش", Modifier.size(44.dp))
        }
        IconButton({ player.forward() }, Modifier.size(64.dp), enabled = here) { Icon(Icons.Default.Forward30, "۳۰ ثانیه جلو", Modifier.size(40.dp)) }
      }
    }
  }
  Row(Modifier.fillMaxWidth().widthIn(max = 520.dp), Arrangement.spacedBy(8.dp)) {
    Tile("سرعت", speedName(player.speed), Modifier.weight(1f)) { onSheet(Sheet.SPEED) }
    Tile("فصل‌ها", persianDigits(book.ready.size), Modifier.weight(1f)) { onSheet(Sheet.CHAPTERS) }
    Tile("تایمر خواب", sleepName(player.sleep), Modifier.weight(1f)) { onSheet(Sheet.SLEEP) }
  }
  OutlinedButton({ onSheet(Sheet.TEXT) }) { Text("دیدن متن") }
  when {
    Power.holds(book) -> {}
    book.working -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        if (book.textFirst != TextFirst.NO) READING else if (here && player.waiting) "فصل بعد تا کمی دیگر آماده می‌شود" else "بقیه‌ی کتاب در حال ساخت است" + left(book)?.let { " • $it مانده" }.orEmpty(), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(6.dp))
      Bar(book.progress, MaterialTheme.colorScheme.secondary)
    }
    book.stage != Stage.DONE -> TextButton({ Maker.start(context, book.id) }) { Text("ساختن بقیه‌ی کتاب") }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun colors() = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun Tile(name: String, value: String, modifier: Modifier, onClick: () -> Unit) {
  Surface(onClick, modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column(Modifier.heightIn(min = 64.dp).padding(4.dp, 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
      Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(value, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
  }
}

@Composable
private fun <T> Choices(title: String, all: List<T>, now: T?, name: (T) -> String, onChoose: (T) -> Unit) {
  Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
    Text(title, Modifier.padding(24.dp, 0.dp, 24.dp, 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    for (x in all) Row(Modifier.fillMaxWidth().clickable { onChoose(x) }.padding(24.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(name(x), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (x == now) FontWeight.Bold else FontWeight.Normal)
      if (x == now) Icon(Icons.Default.Check, "انتخاب شده", tint = MaterialTheme.colorScheme.primary)
    }
  }
}

@Composable
private fun ChapterList(book: Book, player: Player, onOpen: (Int) -> Unit) {
  val place = player.places[book.id]
  val here = if (player.bookId == book.id) player.chapter else place?.takeIf { !it.finished }?.chapter ?: -1
  LazyColumn(Modifier.fillMaxWidth(), rememberLazyListState(maxOf(0, here - 2)), PaddingValues(bottom = 24.dp)) {
    itemsIndexed(book.chapters) { i, c ->
      Row(Modifier.fillMaxWidth().clickable(c.ready) { onOpen(i) }.padding(24.dp, 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        if (i < here || place?.finished == true) Icon(Icons.Default.Check, "شنیده شده", Modifier.size(20.dp), quiet)
        else if (i == here) Icon(Icons.Default.PlayArrow, "این‌جا هستید", Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        else Spacer(Modifier.width(20.dp))
        Text(
          c.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (i == here) FontWeight.Bold else FontWeight.Normal,
          color = if (i == here) MaterialTheme.colorScheme.primary else if (c.ready) MaterialTheme.colorScheme.onSurface else quiet,
        )
        Text(if (c.ready) duration(c.seconds) else "در حال ساخت", style = MaterialTheme.typography.bodySmall, color = quiet)
      }
    }
    if (book.working) item { Text("فصل‌های بعدی کم‌کم اضافه می‌شوند.", Modifier.padding(24.dp, 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
  }
}

private const val READING = "در حال آماده کردن نسخه‌ی خواندنی. وقتی تمام شد، در پوشه‌ی Download ذخیره می‌شود و خبرتان می‌کنیم."

private fun digits(s: String) = s.map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")

fun speedName(v: Float) = digits(v.toString().removeSuffix(".0")) + " برابر"

private fun sleepName(m: Int) = when (m) {
  0 -> "خاموش"
  Player.END_OF_CHAPTER -> "آخر فصل"
  else -> "${persianDigits(m)} دقیقه"
}

fun clock(ms: Int): String {
  val s = ms / 1000
  return digits(if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60))
}
