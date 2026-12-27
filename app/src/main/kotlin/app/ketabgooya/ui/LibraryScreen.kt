package app.ketabgooya.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ketabgooya.Book
import app.ketabgooya.Library
import app.ketabgooya.Player
import app.ketabgooya.Power
import app.ketabgooya.R
import app.ketabgooya.Stage
import app.ketabgooya.book.SpeechText.persianDigits

/** One line about a book: how far the listener is, or how far making it is. */
fun status(b: Book, player: Player): String {
  val place = player.places[b.id]
  val ready = b.ready.size
  return when {
    Power.holds(b) && ready == 0 -> "منتظر شارژر"
    Power.holds(b) -> "${persianDigits(ready)} فصل آماده‌ی شنیدن • بقیه منتظر شارژر"
    b.stage == Stage.FAILED && ready == 0 -> b.error
    ready == 0 && b.stage == Stage.WAITING -> "در نوبت ساخت"
    ready == 0 && b.working -> "فصل اول در حال ساخت است"
    ready == 0 -> "هنوز ساخته نشده"
    place?.finished == true -> "تمام شد ✓"
    b.working -> "${persianDigits(ready)} فصل آماده‌ی شنیدن • بقیه در حال ساخت"
    place != null -> "${duration(left(b, place.chapter, place.ms))} مانده"
    else -> "شروع نشده • ${duration(b.ready.sumOf { it.seconds })}"
  }
}

fun left(b: Book, chapter: Int, ms: Int) = b.ready.drop(chapter).sumOf { it.seconds } - ms / 1000.0

fun heard(b: Book, player: Player): Float {
  val p = player.places[b.id] ?: return 0f
  val all = b.ready.sumOf { it.seconds }
  return if (p.finished) 1f else if (all <= 0) 0f else (1 - left(b, p.chapter, p.ms) / all).toFloat().coerceIn(0f, 1f)
}

fun duration(seconds: Double): String {
  val minutes = Math.round(seconds / 60).toInt()
  return when {
    minutes < 1 -> "کمتر از یک دقیقه"
    minutes < 60 -> "${persianDigits(minutes)} دقیقه"
    minutes % 60 == 0 -> "${persianDigits(minutes / 60)} ساعت"
    else -> "${persianDigits(minutes / 60)} ساعت و ${persianDigits(minutes % 60)} دقیقه"
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(library: Library, player: Player, adding: Boolean, snackbar: SnackbarHostState, onAdd: (Uri) -> Unit, onOpen: (String) -> Unit, onSamples: () -> Unit, onGuide: () -> Unit, onSettings: () -> Unit) {
  val books by library.books.collectAsState()
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onAdd) }
  val pick = { if (!adding) picker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain")) }
  val newcomer = books.none { it.id != Library.SAMPLE }
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("کتاب گویا", fontWeight = FontWeight.Bold) },
        actions = {
          IconButton(onGuide) { Icon(Icons.AutoMirrored.Outlined.HelpOutline, "راهنما") }
          IconButton(onSettings) { Icon(Icons.Outlined.Settings, "تنظیمات") }
        },
      )
    },
    bottomBar = {
      if (!newcomer) Surface(shadowElevation = 8.dp) {
        AddButtons(adding, pick, onSamples, Modifier.navigationBarsPadding().padding(16.dp, 12.dp))
      }
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    if (newcomer) {
      Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp, 8.dp, 24.dp, 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_book_wave), null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
        Text("کتابتان را بشنوید", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Steps()
        Spacer(Modifier.height(24.dp))
        AddButtons(adding, pick, onSamples)
        for (b in books) {
          Text("یا همین حالا این داستان کوتاه را گوش کنید", Modifier.padding(top = 32.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
          BookRow(b, player) { onOpen(b.id) }
        }
      }
    } else {
      val now = books.filter { it.ready.isNotEmpty() && player.places[it.id]?.finished == false }.maxByOrNull { player.places[it.id]!!.at }
      LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp)) {
        if (now != null) item(key = "now") { NowCard(now, player) { onOpen(now.id) } }
        val rest = books.filter { it.id != now?.id }
        if (now != null && rest.isNotEmpty()) item(key = "title") {
          Text("کتاب‌های من", Modifier.padding(top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(rest, key = { it.id }) { BookRow(it, player) { onOpen(it.id) } }
      }
    }
  }
}

/** The two ways to a new book: a file of the reader's own, or one of the sample books. */
@Composable
private fun AddButtons(adding: Boolean, onPick: () -> Unit, onSamples: () -> Unit, modifier: Modifier = Modifier) {
  Row(modifier.widthIn(max = 480.dp).fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
    Button(onPick, Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp, 14.dp)) {
      if (adding) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp) else Icon(Icons.Default.Add, null, Modifier.size(20.dp))
      Spacer(Modifier.width(8.dp))
      Text(if (adding) "کمی صبر کنید…" else "کتاب از این گوشی", textAlign = TextAlign.Center)
    }
    FilledTonalButton(onSamples, Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp, 14.dp)) {
      Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(20.dp))
      Spacer(Modifier.width(8.dp))
      Text("چند کتاب نمونه", textAlign = TextAlign.Center)
    }
  }
}

@Composable
private fun NowCard(b: Book, player: Player, onClick: () -> Unit) {
  val place = player.places[b.id] ?: return
  val on = player.playing && player.bookId == b.id
  Surface(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
    Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
      Cover(b.title, Modifier.width(68.dp))
      Column(Modifier.weight(1f)) {
        Text(b.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
          b.chapters.getOrNull(place.chapter)?.title.orEmpty() + if (b.working) "" else " • ${duration(left(b, place.chapter, place.ms))} مانده",
          style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Bar(heard(b, player), MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
      }
      FilledIconButton({ player.toggle(b.id) }, Modifier.size(56.dp), colors = IconButtonDefaults.filledIconButtonColors(MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary)) {
        Icon(if (on) Icons.Default.Pause else Icons.Default.PlayArrow, if (on) "مکث" else "ادامه‌ی ${b.title}", Modifier.size(32.dp))
      }
    }
  }
}

@Composable
private fun BookRow(b: Book, player: Player, onClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Cover(b.title, Modifier.width(54.dp))
    Column(Modifier.weight(1f)) {
      Text(b.title, Modifier.fillMaxWidth(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Right, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(
        status(b, player), style = MaterialTheme.typography.bodySmall,
        color = if (b.stage == Stage.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (b.working) {
        Spacer(Modifier.height(6.dp))
        Bar(b.progress, MaterialTheme.colorScheme.secondary)
      } else if (heard(b, player) in 0.001f..0.999f) {
        Spacer(Modifier.height(6.dp))
        Bar(heard(b, player), MaterialTheme.colorScheme.primary)
      }
    }
  }
}
