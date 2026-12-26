package app.ketabgooya

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.IntentCompat
import app.ketabgooya.ui.BookScreen
import app.ketabgooya.ui.CorrectionsScreen
import app.ketabgooya.ui.KetabTheme
import app.ketabgooya.ui.LibraryScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
  private lateinit var player: Player
  private var incoming by mutableStateOf<Uri?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    player = Player(applicationContext)
    if (savedInstanceState == null) incoming = file(intent)
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
    // books that were being made when the phone was turned off
    library.books.value.firstOrNull { it.working }?.let { Maker.start(this, it.id) }
    setContent {
      var openBook by remember { mutableStateOf(savedInstanceState?.getString("book")) }
      var corrections by remember { mutableStateOf(false) }
      val snackbar = remember { SnackbarHostState() }
      current = openBook
      LaunchedEffect(incoming) {
        val uri = incoming ?: return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { library.add(uri) } }
          .onSuccess { openBook = it.id; corrections = false; incoming = null }  // changing incoming cancels this block, so last
          .onFailure { e ->
            snackbar.showSnackbar(e.message?.takeIf { m -> m.any { it in 'آ'..'ی' } } ?: "این فایل اضافه نشد.")
            incoming = null
          }
      }
      LaunchedEffect(player.playing) {
        while (player.playing) {
          player.tick()
          delay(500)
        }
      }
      KetabTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          val id = openBook
          BackHandler(corrections || id != null) { if (corrections) corrections = false else openBook = null }
          when {
            corrections -> CorrectionsScreen(library) { corrections = false }
            id != null -> BookScreen(library, player, id, snackbar) { openBook = null }
            else -> LibraryScreen(library, snackbar, onAdd = { incoming = it }, onOpen = { openBook = it }, onCorrections = { corrections = true })
          }
        }
      }
    }
  }

  private var current: String? = null

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putString("book", current)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    file(intent)?.let { incoming = it }
  }

  private fun file(intent: Intent?): Uri? = when (intent?.action) {
    Intent.ACTION_VIEW -> intent.data
    Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
    else -> null
  }?.takeIf { it.scheme == "content" }  // never a path another app made up

  override fun onStop() {
    super.onStop()
    player.remember()
  }

  override fun onDestroy() {
    player.stop()
    super.onDestroy()
  }
}
