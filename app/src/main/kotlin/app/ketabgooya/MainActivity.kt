package app.ketabgooya

import android.Manifest
import android.content.ComponentName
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.IntentCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.ketabgooya.ui.BookScreen
import app.ketabgooya.ui.CorrectionsScreen
import app.ketabgooya.ui.GuideScreen
import app.ketabgooya.ui.KetabTheme
import app.ketabgooya.ui.LibraryScreen
import app.ketabgooya.ui.SamplesScreen
import app.ketabgooya.ui.SettingsScreen
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
  private var incoming by mutableStateOf<Uri?>(null)
  private var controller: ListenableFuture<MediaController>? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (savedInstanceState == null) incoming = file(intent)
    val welcome = savedInstanceState == null && incoming == null && library.isNewHere()
    // books that were being made when the phone was turned off
    Maker.wake(this)
    setContent {
      var openBook by rememberSaveable { mutableStateOf<String?>(null) }
      var settings by rememberSaveable { mutableStateOf(false) }
      var corrections by rememberSaveable { mutableStateOf(false) }
      var samples by rememberSaveable { mutableStateOf(false) }
      var guide by rememberSaveable { mutableStateOf(welcome) }
      val snackbar = remember { SnackbarHostState() }
      fun added(book: Book) {
        corrections = false
        settings = false
        guide = false
        samples = false
        openBook = book.id
        if (book.stage == Stage.WAITING) Maker.start(this, book.id)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
      }
      LaunchedEffect(incoming) {
        val uri = incoming ?: return@LaunchedEffect
        // changing incoming cancels this block, so that comes last
        runCatching { withContext(Dispatchers.IO) { library.add(uri) } }.onSuccess {
          added(it)
          incoming = null
        }.onFailure { e ->
          android.util.Log.e("KetabGooya", "adding", e)
          incoming = null
          failure = e.message?.takeIf { m -> m.any { it in 'آ'..'ی' } } ?: "این فایل اضافه نشد."
        }
      }
      LaunchedEffect(failure) {
        snackbar.showSnackbar(failure ?: return@LaunchedEffect)
        failure = null
      }
      KetabTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          val id = openBook?.takeIf { library.book(it) != null }
          BackHandler(guide || corrections || settings || samples || id != null) { if (guide) guide = false else if (corrections) corrections = false else if (settings) settings = false else if (samples) samples = false else openBook = null }
          when {
            guide -> GuideScreen { guide = false }
            corrections -> CorrectionsScreen(library) { corrections = false }
            settings -> SettingsScreen({ corrections = true }) { settings = false }
            samples -> SamplesScreen(library, snackbar, ::added) { samples = false }
            id != null -> BookScreen(library, player, id, snackbar) { openBook = null }
            else -> LibraryScreen(library, player, incoming != null, snackbar, { incoming = it }, { openBook = it }, { samples = true }, { guide = true }) { settings = true }
          }
        }
      }
    }
  }

  private var failure by mutableStateOf<String?>(null)

  override fun onStart() {
    super.onStart()
    // being connected is what starts the service; the screens use the player itself
    controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
  }

  override fun onStop() {
    super.onStop()
    controller?.let(MediaController::releaseFuture)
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
}
