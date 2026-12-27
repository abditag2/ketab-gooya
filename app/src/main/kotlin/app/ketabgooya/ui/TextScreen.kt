package app.ketabgooya.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.ketabgooya.Book
import app.ketabgooya.Library
import app.ketabgooya.Player

/** The chapter as the voice says it. The sentence being said is marked, and a touch on another goes there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextScreen(book: Book, player: Player, library: Library, onClose: () -> Unit) {
  val here = player.bookId == book.id
  val place = player.places[book.id]?.takeIf { !it.finished }
  val chapter = if (here) player.chapter else place?.chapter ?: 0
  val at = if (here) player.position else place?.ms ?: 0
  val text = remember(book.id, chapter) { library.text(book.id, chapter) }
  val now = text.indexOfLast { it.at <= at + 50 }
  val list = rememberLazyListState()
  LaunchedEffect(chapter, now) {
    if (now >= 0 && !list.isScrollInProgress && list.layoutInfo.visibleItemsInfo.drop(1).dropLast(2).none { it.index == now }) list.animateScrollToItem(maxOf(0, now - 1))
  }
  Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    // a dialog has a window of its own, whose clock and battery are white unless told otherwise
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
      (view.parent as? DialogWindowProvider)?.window?.let { WindowCompat.getInsetsController(it, view).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light } }
    }
    Scaffold(
      Modifier.fillMaxSize(),
      topBar = {
        TopAppBar(
          { Text(book.chapters.getOrNull(chapter)?.title.orEmpty(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
          navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } },
          actions = {
            val on = here && player.playing
            IconButton({ player.toggle(book.id) }) { Icon(if (on) Icons.Default.Pause else Icons.Default.PlayArrow, if (on) "مکث" else "پخش") }
          },
        )
      },
    ) { padding ->
      if (text.isEmpty()) {
        Text("متن این فصل موجود نیست. از گزینه‌های کتاب «ساختن دوباره» را بزنید.", Modifier.padding(padding).padding(24.dp))
      } else {
        LazyColumn(Modifier.padding(padding), list, PaddingValues(12.dp, 0.dp, 12.dp, 48.dp)) {
          itemsIndexed(text) { i, s ->
            Surface(
              Modifier.fillMaxWidth().padding(bottom = if (s.endsParagraph) 16.dp else 0.dp).clickable { if (!here) player.open(book.id, chapter); player.seek(s.at) },
              shape = MaterialTheme.shapes.medium, color = if (i == now) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background,
            ) { Text(s.text, Modifier.padding(12.dp, 6.dp), style = MaterialTheme.typography.bodyLarge, lineHeight = 30.sp) }
          }
        }
      }
    }
  }
}
