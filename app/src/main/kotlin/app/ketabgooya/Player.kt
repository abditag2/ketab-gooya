package app.ketabgooya

import android.content.Context
import android.media.MediaPlayer
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player.Listener
import androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Player.STATE_IDLE
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Where the listener is in a book. */
data class Place(val chapter: Int, val ms: Int, val finished: Boolean, val at: Long)

/** Plays books and remembers the place in each. One for the app; [PlaybackService] shows it on the lock screen. */
class Player(private val context: Context) {
  private val scope = MainScope()
  private val prefs = context.getSharedPreferences("listening", Context.MODE_PRIVATE)
  private var sample: MediaPlayer? = null

  val places = mutableStateMapOf<String, Place>()
  var bookId by mutableStateOf<String?>(null)
    private set
  var chapter by mutableIntStateOf(0)
    private set
  var playing by mutableStateOf(false)
    private set
  var position by mutableIntStateOf(0)
    private set
  var duration by mutableIntStateOf(0)
    private set
  var speed by mutableFloatStateOf(prefs.getFloat("speed", 1f))
    private set

  /** Everything made so far was heard, and more is coming. */
  var waiting by mutableStateOf(false)
    private set
  private var waitingSince = 0L

  /** Sleep timer: minutes, [END_OF_CHAPTER], or 0 for off. */
  var sleep by mutableIntStateOf(0)
    private set
  var sleepAt by mutableLongStateOf(0)  // elapsedRealtime
    private set

  val exo: ExoPlayer = ExoPlayer.Builder(context)
    .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
    .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL)
    .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(30_000).build()

  init {
    for ((key, value) in prefs.all) if (key.startsWith("book.")) {
      val v = value.toString().split(' ')
      runCatching { places[key.removePrefix("book.")] = Place(v[0].toInt(), v[1].toInt(), v[2] == "1", v[3].toLong()) }
    }
    exo.setPlaybackSpeed(speed)
    exo.addListener(object : Listener {
      override fun onIsPlayingChanged(isPlaying: Boolean) {
        playing = isPlaying
        if (isPlaying) waiting = false
        look()
        remember()
      }

      override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
        if (reason == MEDIA_ITEM_TRANSITION_REASON_AUTO && sleep == END_OF_CHAPTER) {
          exo.pause()
          sleep(0)
        }
        look()
        remember()
      }

      override fun onPlaybackStateChanged(state: Int) {
        look()
        if (state == STATE_ENDED) {
          if (sleep == END_OF_CHAPTER) {
            sleep(0)
            exo.pause()
          }
          val b = bookId?.let(context.library::book) ?: return
          if (b.working) {
            waiting = true
            waitingSince = SystemClock.elapsedRealtime()
          } else remember(finished = b.stage == Stage.DONE)
        }
      }

      override fun onPlayerError(error: PlaybackException) {
        android.util.Log.e("KetabGooya", "playing", error)
      }
    })
    scope.launch {
      var saved = 0L
      while (true) {
        delay(500)
        if (!playing) continue
        look()
        if (sleep > 0 && SystemClock.elapsedRealtime() >= sleepAt) {
          exo.pause()
          sleep(0)
        }
        if (SystemClock.elapsedRealtime() - saved > 5000) {
          saved = SystemClock.elapsedRealtime()
          remember()
        }
      }
    }
    scope.launch { context.library.books.collect { follow() } }
  }

  /** Adds chapters that became ready to what is being played. */
  private fun follow() {
    val id = bookId ?: return
    val b = context.library.book(id) ?: return stop()
    val have = exo.mediaItemCount
    val ready = b.ready
    if (ready.size < have) return stop()  // made anew
    if (ready.size == have) return
    exo.addMediaItems((have until ready.size).map { item(b, it) })
    if (waiting) {
      waiting = false
      exo.seekTo(have, 0)
      // someone still listening wants the next chapter; someone who left long ago does not want a sudden voice
      if (exo.playWhenReady && SystemClock.elapsedRealtime() - waitingSince > 10 * 60_000) exo.pause()
      look()
      remember()
    }
  }

  private fun item(b: Book, i: Int) = MediaItem.Builder().setMediaId("${b.id}/$i").setUri(android.net.Uri.fromFile(context.library.audio(b.id, i)))
    .setMediaMetadata(
      MediaMetadata.Builder().setTitle(b.title).setArtist(b.chapters[i].title).setAlbumTitle(b.title)
        .setArtworkData(Covers.png(b.title), MediaMetadata.PICTURE_TYPE_FRONT_COVER).build(),
    ).build()

  /** Goes on where the listener left the book, or at the start of [at]. */
  fun open(id: String, at: Int? = null) {
    val b = context.library.book(id) ?: return
    val ready = b.ready
    if (ready.isEmpty()) return
    endSample()
    val place = places[id]?.takeIf { !it.finished && it.chapter < ready.size }
    val c = at ?: place?.chapter ?: 0
    val ms = if (at != null) 0 else maxOf(0, (place?.ms ?: 0) - 2000)  // two seconds back, to get into it again
    if (bookId != id || exo.playbackState == STATE_IDLE) {
      remember()
      waiting = false
      bookId = id
      exo.setMediaItems(ready.indices.map { item(b, it) }, c, ms.toLong())
      exo.prepare()
    } else if (at != null || exo.playbackState == STATE_ENDED) exo.seekTo(c, ms.toLong())
    exo.play()
  }

  fun toggle(id: String) {
    if (playing && bookId == id) exo.pause() else if (bookId == id && exo.playbackState != STATE_ENDED && exo.playbackState != STATE_IDLE) {
      endSample()
      exo.play()
    } else open(id)
  }

  fun seek(ms: Int) {
    exo.seekTo(ms.toLong())
    look()
    remember()
  }

  fun back() = exo.seekBack().also { look() }
  fun forward() = exo.seekForward().also { look() }

  fun changeSpeed(value: Float) {
    speed = value
    exo.setPlaybackSpeed(value)
    prefs.edit().putFloat("speed", value).apply()
  }

  fun sleep(minutes: Int) {
    sleep = minutes
    sleepAt = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
  }

  private fun look() {
    if (bookId == null) return
    chapter = exo.currentMediaItemIndex
    position = exo.currentPosition.toInt()
    duration = exo.duration.let { if (it == C.TIME_UNSET) 0 else it.toInt() }
  }

  private fun remember(finished: Boolean = false) {
    val id = bookId ?: return
    if (exo.mediaItemCount == 0) return
    val p = Place(exo.currentMediaItemIndex, exo.currentPosition.toInt(), finished, System.currentTimeMillis())
    places[id] = p
    prefs.edit().putString("book.$id", "${p.chapter} ${p.ms} ${if (finished) 1 else 0} ${p.at}").apply()
  }

  fun stop() {
    bookId = null
    exo.stop()
    exo.clearMediaItems()
    playing = false
    waiting = false
    position = 0
  }

  fun forget(id: String) {
    if (bookId == id) stop()
    places.remove(id)
    prefs.edit().remove("book.$id").apply()
  }

  /** Plays a voice's sample; a book that is playing pauses. */
  fun sample(file: File) {
    exo.pause()
    endSample()
    val m = MediaPlayer()
    runCatching {
      m.setDataSource(file.path)
      m.prepare()
      m.setOnCompletionListener { endSample() }
      m.start()
      sample = m
    }.onFailure { m.release() }
  }

  fun endSample() {
    sample?.release()
    sample = null
  }

  companion object {
    const val END_OF_CHAPTER = -1
  }
}
