package app.ketabgooya.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ketabgooya.Book
import app.ketabgooya.Library
import app.ketabgooya.R
import app.ketabgooya.Stage
import app.ketabgooya.book.SpeechText.persianDigits

/** Making a book is a short stage of reading pages and a long one of speaking; both move one bar. */
fun progress(b: Book): Float = when (b.stage) {
  Stage.READING -> if (b.total == 0) 0f else b.done.toFloat() / b.total
  Stage.SPEAKING -> if (b.total == 0) 0f else ((b.done + b.fraction) / b.total).coerceAtMost(1f)
  else -> 0f
}

fun status(b: Book): String = when (b.stage) {
  Stage.WAITING -> "در صف"
  Stage.READING -> if (b.total == 0) "باز کردن کتاب" else "خواندن صفحه‌ی ${persianDigits(minOf(b.done + 1, b.total))} از ${persianDigits(b.total)}"
  Stage.SPEAKING -> "ساخت صدا: فصل ${persianDigits(minOf(b.done + 1, b.total))} از ${persianDigits(b.total)}"
  Stage.DONE -> "آماده • ${duration(b.chapters.sumOf { it.seconds })}"
  Stage.STOPPED -> if (b.chapters.any { it.ready }) "متوقف شده" else "هنوز ساخته نشده"
  Stage.FAILED -> b.error
}

fun duration(seconds: Double): String {
  val minutes = (seconds / 60).toInt()
  return when {
    minutes < 1 -> "${persianDigits(seconds.toInt())} ثانیه"
    minutes < 60 -> "${persianDigits(minutes)} دقیقه"
    else -> "${persianDigits(minutes / 60)} ساعت و ${persianDigits(minutes % 60)} دقیقه"
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(library: Library, snackbar: SnackbarHostState, onAdd: (Uri) -> Unit, onOpen: (String) -> Unit, onCorrections: () -> Unit) {
  val books by library.books.collectAsState()
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onAdd) }
  val pick = { picker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain")) }
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("کتاب گویا", fontWeight = FontWeight.Bold) },
        actions = { IconButton(onCorrections) { Icon(Icons.Outlined.Spellcheck, "اصلاح تلفظ") } },
      )
    },
    floatingActionButton = {
      if (books.isNotEmpty()) ExtendedFloatingActionButton(onClick = pick, icon = { Icon(Icons.Default.Add, null) }, text = { Text("افزودن کتاب") })
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    if (books.isEmpty()) {
      Column(Modifier.padding(padding).padding(32.dp).fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_book_wave), null, Modifier.size(150.dp), tint = MaterialTheme.colorScheme.primary)
        Text("کتابتان را بشنوید", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
          "یک PDF یا EPUB یا فایل متنی انتخاب کنید تا به کتاب صوتی تبدیل شود. کتاب‌های اسکن‌شده هم خوانده می‌شوند. همه‌چیز روی گوشی انجام می‌شود و اینترنت لازم نیست.",
          textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(pick) { Text("انتخاب کتاب") }
      }
    } else {
      LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(books, key = { it.id }) { BookCard(it) { onOpen(it.id) } }
      }
    }
  }
}

@Composable
private fun BookCard(b: Book, onClick: () -> Unit) {
  Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
    Column(Modifier.padding(16.dp)) {
      Text(b.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Right, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Spacer(Modifier.height(4.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          status(b), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
          color = if (b.stage == Stage.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(b.kind.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (b.working) {
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator({ progress(b) }, Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.outlineVariant, drawStopIndicator = {})
      }
    }
  }
}
