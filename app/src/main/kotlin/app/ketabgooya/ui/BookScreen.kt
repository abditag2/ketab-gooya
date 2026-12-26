package app.ketabgooya.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.ketabgooya.Book
import app.ketabgooya.Library
import app.ketabgooya.Maker
import app.ketabgooya.Models
import app.ketabgooya.Player
import app.ketabgooya.Stage
import app.ketabgooya.AudioFile
import app.ketabgooya.book.SpeechText.persianDigits
import app.ketabgooya.voice.Voice
import app.ketabgooya.voice.VoiceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookScreen(library: Library, player: Player, id: String, snackbar: SnackbarHostState, onBack: () -> Unit) {
  val books by library.books.collectAsState()
  val book = books.find { it.id == id } ?: return
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var deleting by remember { mutableStateOf(false) }
  var saving by remember { mutableStateOf(false) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(book.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } },
        actions = { IconButton({ deleting = true }) { Icon(Icons.Outlined.Delete, "حذف کتاب") } },
      )
    },
    bottomBar = { if (player.bookId == id) PlayerBar(player, book) },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
      item {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
          Text(
            status(book), style = MaterialTheme.typography.bodyLarge,
            color = if (book.stage == Stage.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(12.dp))
          when {
            book.working -> {
              LinearProgressIndicator({ progress(book) }, Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.outlineVariant, drawStopIndicator = {})
              Spacer(Modifier.height(8.dp))
              Text("می‌توانید از برنامه بیرون بروید؛ کار ادامه پیدا می‌کند.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Spacer(Modifier.height(8.dp))
              OutlinedButton({ Maker.stop(context, id) }) { Text("توقف") }
            }
            book.chapters.none { it.ready } -> {
              VoicePicker(book, library, player)
              Spacer(Modifier.height(16.dp))
              Button({ Maker.start(context, id) }, Modifier.fillMaxWidth()) { Text(if (book.stage == Stage.FAILED) "دوباره امتحان کن" else "ساخت کتاب صوتی") }
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              if (book.stage != Stage.DONE) Button({ Maker.start(context, id) }) { Text("ادامه") }
              Button({
                saving = true
                scope.launch {
                  val message = runCatching { withContext(Dispatchers.IO) { library.export(book) } }
                    .fold({ "${persianDigits(it)} فایل در پوشه‌ی Music/کتاب گویا ذخیره شد." }, { "ذخیره نشد. فضای خالی گوشی را بررسی کنید." })
                  saving = false
                  snackbar.showSnackbar(message)
                }
              }, enabled = !saving) { Text("ذخیره‌ی فایل‌ها") }
              OutlinedButton({ player.stop(); library.clearAudio(id); library.update(id) { it.copy(stage = Stage.STOPPED) } }) { Text("تغییر صدا") }
            }
          }
          Spacer(Modifier.height(16.dp))
        }
      }
      if (book.chapters.any { it.ready }) {
        val (chapter, ms) = player.place(id)
        if (player.bookId != id && ms > 0 && book.chapters.getOrNull(chapter)?.ready == true) item {
          TextButton({ player.open(id, chapter, ms) }, Modifier.padding(horizontal = 8.dp)) {
            Text("ادامه از ${book.chapters[chapter].title}، ${clock(ms)}")
          }
        }
      }
      itemsIndexed(book.chapters) { i, c ->
        val current = player.bookId == id && player.chapter == i
        Row(
          Modifier.fillMaxWidth().clickable(enabled = c.ready) { if (current) player.toggle() else player.open(id, i) }.padding(horizontal = 16.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(persianDigits(i + 1), Modifier.width(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
          Column(Modifier.weight(1f)) {
            Text(
              c.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
              color = if (current) MaterialTheme.colorScheme.primary else if (c.ready) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (c.ready) Text(duration(c.seconds), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          if (c.ready) {
            IconButton({ share(context, library.audio(id, i)) }) { Icon(Icons.Outlined.Share, "فرستادن ${c.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(if (current && player.playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
          }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
      }
    }
  }
  if (deleting) AlertDialog(
    { deleting = false },
    confirmButton = {
      TextButton({
        deleting = false
        if (player.bookId == id) player.stop()
        onBack()
        library.delete(id)
      }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
    },
    dismissButton = { TextButton({ deleting = false }) { Text("نه") } },
    title = { Text("این کتاب حذف شود؟") },
    text = { Text("صداهای ساخته‌شده هم پاک می‌شوند. فایل‌هایی که در پوشه‌ی Music ذخیره کرده‌اید می‌مانند.") },
  )
}

private fun share(context: android.content.Context, file: File) {
  val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
  val send = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  context.startActivity(Intent.createChooser(send, null))
}

private const val SAMPLE = "شبِ سردِ زمستان بود و صدای باد در کوچه‌های باریک می‌پیچید. مادر چراغ را روشن کرد و کنار پنجره نشست."

@Composable
private fun VoicePicker(book: Book, library: Library, player: Player) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var making by remember { mutableStateOf<VoiceId?>(null) }
  Text("صدا", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
  for (v in VoiceId.entries.filter { Models.has(context, it) }) {
    Row(
      Modifier.fillMaxWidth().selectable(book.voice == v, role = Role.RadioButton) { library.update(book.id) { it.copy(voice = v) } }.padding(vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      RadioButton(book.voice == v, null, Modifier.padding(12.dp))
      Column(Modifier.weight(1f)) {
        Text(v.title, fontWeight = FontWeight.Medium)
        Text(v.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (making == v) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
      else IconButton({
        making = v
        scope.launch {
          val file = File(context.cacheDir, "sample-${v.name}.m4a")
          runCatching {
            if (!file.exists()) withContext(Dispatchers.Default) {
              Models.voice(context, v).use { voice -> AudioFile(file, Voice.SAMPLE_RATE).use { out -> out.write(voice.speak(SAMPLE)); out.finish() } }
            }
            player.sample(file)
          }.onFailure { android.util.Log.e("KetabGooya", "sample", it) }
          making = null
        }
      }, enabled = making == null) { Icon(Icons.Default.PlayArrow, "نمونه‌ی صدای ${v.title}") }
    }
  }
}

fun clock(ms: Int): String {
  val s = ms / 1000
  return "%d:%02d".format(s / 60, s % 60).map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")
}

@Composable
private fun PlayerBar(player: Player, book: Book) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
    Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
      Text(book.chapters.getOrNull(player.chapter)?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
      Slider(player.position.toFloat(), { player.seek(it.toInt()) }, valueRange = 0f..maxOf(1f, player.duration.toFloat()))
      Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(clock(player.position), style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton({ player.seek(player.position - 10_000) }) { Icon(Icons.Default.Replay10, "۱۰ ثانیه عقب") }
          FilledIconButton({ player.toggle() }, Modifier.padding(horizontal = 8.dp).size(52.dp)) {
            Icon(if (player.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (player.playing) "مکث" else "پخش")
          }
          IconButton({ player.seek(player.position + 30_000) }) { Icon(Icons.Default.Forward30, "۳۰ ثانیه جلو") }
        }
        val speeds = listOf(1f, 1.25f, 1.5f, 1.75f, 0.75f)
        TextButton({ player.changeSpeed(speeds[(speeds.indexOf(player.speed) + 1) % speeds.size]) }) {
          Text("${player.speed.toString().removeSuffix(".0").map { if (it in '0'..'9') '۰' + (it - '0') else if (it == '.') '٫' else it }.joinToString("")}×")
        }
      }
    }
  }
}
