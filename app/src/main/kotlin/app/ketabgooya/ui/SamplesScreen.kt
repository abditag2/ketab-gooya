package app.ketabgooya.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ketabgooya.Book
import app.ketabgooya.Library
import app.ketabgooya.Sample
import app.ketabgooya.Samples
import app.ketabgooya.book.SpeechText.persianDigits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The sample books: a touch downloads one and starts making its audio. Leaving the page stops the download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamplesScreen(library: Library, snackbar: SnackbarHostState, onAdded: (Book) -> Unit, onBack: () -> Unit) {
  val mine by library.books.collectAsState()
  var samples by remember { mutableStateOf<List<Sample>?>(null) }
  var failed by remember { mutableStateOf(false) }
  var attempt by remember { mutableIntStateOf(0) }
  var coming by remember { mutableStateOf<String?>(null) }  // the one being downloaded
  var share by remember { mutableFloatStateOf(0f) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(attempt) {
    failed = false
    try {
      samples = withContext(Dispatchers.IO) { Samples.list() }
    } catch (e: Exception) {
      if (e is CancellationException) throw e
      android.util.Log.e("KetabGooya", "sample books", e)
      failed = true
    }
  }
  fun get(sample: Sample) {
    coming = sample.id
    share = 0f
    scope.launch {
      try {
        onAdded(withContext(Dispatchers.IO) { library.add(sample) { ensureActive(); share = it } })
      } catch (e: Exception) {
        if (e is CancellationException) throw e
        android.util.Log.e("KetabGooya", "downloading", e)
        coming = null
        snackbar.showSnackbar("کتاب گرفته نشد. اینترنت و جای خالی گوشی را ببینید و دوباره امتحان کنید.")
      }
    }
  }
  Scaffold(
    topBar = {
      TopAppBar({ Text("کتاب‌های نمونه", fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } })
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    val list = samples
    if (list.isNullOrEmpty()) Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), Alignment.Center) {
      if (failed || list != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (failed) "فهرست کتاب‌ها باز نشد. اینترنت گوشی روشن است؟" else "فعلاً کتابی این‌جا نیست. بعداً سر بزنید.", textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button({ samples = null; attempt++ }) { Text("دوباره امتحان کن") }
      } else CircularProgressIndicator()
    } else LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp)) {
      item {
        Text(
          "روی هر کتاب بزنید تا از اینترنت گرفته شود و ساختن صدایش شروع شود. اینترنت فقط برای همین لازم است.",
          Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      items(list, key = { it.id }) { s ->
        val have = mine.find { it.from == s.id }
        Row(
          Modifier.fillMaxWidth().clickable(coming == null) { if (have != null) onAdded(have) else get(s) }.padding(vertical = 12.dp),
          Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
          Cover(s.title, Modifier.width(54.dp))
          Column(Modifier.weight(1f)) {
            Text(s.title, Modifier.fillMaxWidth(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Right, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val on = coming == s.id
            Text(
              if (on) "در حال گرفتن… ${persianDigits((share * 100).toInt())}٪" else if (have != null) "در کتاب‌های شما هست" else "گرفتن و ساختن صدا",
              style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (on) {
              Spacer(Modifier.height(6.dp))
              Bar(share, MaterialTheme.colorScheme.secondary)
            }
          }
        }
      }
    }
  }
}
