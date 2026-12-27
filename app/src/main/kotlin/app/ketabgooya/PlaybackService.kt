package app.ketabgooya

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player.COMMAND_SEEK_BACK
import androidx.media3.common.Player.COMMAND_SEEK_FORWARD
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Keeps a book playing when the app is not on the screen, with buttons on the lock screen and on headphones. */
class PlaybackService : MediaSessionService() {
  private var session: MediaSession? = null

  @OptIn(UnstableApi::class)  // where the buttons stand
  override fun onCreate() {
    super.onCreate()
    val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    session = MediaSession.Builder(this, player.exo).setSessionActivity(open).setMediaButtonPreferences(
      listOf(
        CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10).setPlayerCommand(COMMAND_SEEK_BACK).setDisplayName("۱۰ ثانیه عقب").setSlots(CommandButton.SLOT_BACK).build(),
        CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setPlayerCommand(COMMAND_SEEK_FORWARD).setDisplayName("۳۰ ثانیه جلو").setSlots(CommandButton.SLOT_FORWARD).build(),
      ),
    ).build()
  }

  override fun onGetSession(controller: MediaSession.ControllerInfo) = session

  override fun onDestroy() {
    session?.release()  // the player itself belongs to the app
    session = null
    super.onDestroy()
  }
}
