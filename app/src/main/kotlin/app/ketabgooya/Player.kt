package app.ketabgooya

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Plays one chapter after another and remembers the place in every book. */
class Player(private val context: Context) {
  private val places = context.getSharedPreferences("places", Context.MODE_PRIVATE)
  private var media: MediaPlayer? = null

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
  var speed by mutableFloatStateOf(places.getFloat("speed", 1f))
    private set

  /** (chapter, milliseconds) where the reader left the book. */
  fun place(id: String): Pair<Int, Int> = places.getInt("$id.chapter", 0) to places.getInt("$id.ms", 0)

  fun open(id: String, index: Int, ms: Int = 0) {
    stop()
    val m = MediaPlayer()
    try {
      m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
      m.setWakeMode(context, android.os.PowerManager.PARTIAL_WAKE_LOCK)
      m.setDataSource(context.library.audio(id, index).path)
      m.prepare()
    } catch (e: Exception) {
      m.release()
      return
    }
    media = m
    bookId = id
    chapter = index
    duration = m.duration
    m.seekTo(ms.coerceIn(0, duration))
    m.setOnCompletionListener {
      val next = index + 1
      if (context.library.book(id)?.chapters?.getOrNull(next)?.ready == true) open(id, next) else {
        playing = false
        position = duration
      }
    }
    play()
  }

  private fun play() {
    val m = media ?: return
    m.playbackParams = m.playbackParams.setSpeed(speed)  // also starts it
    m.start()
    playing = true
    tick()
  }

  fun toggle() {
    val m = media ?: return
    if (playing) {
      m.pause()
      playing = false
      remember()
    } else play()
  }

  fun seek(ms: Int) {
    val m = media ?: return
    m.seekTo(ms.coerceIn(0, duration))
    position = ms.coerceIn(0, duration)
    remember()
  }

  fun changeSpeed(value: Float) {
    speed = value
    places.edit().putFloat("speed", value).apply()
    if (playing) media?.let { it.playbackParams = it.playbackParams.setSpeed(value) }
  }

  fun tick() {
    media?.let { position = it.currentPosition }
  }

  fun remember() {
    val id = bookId ?: return
    tick()
    places.edit().putInt("$id.chapter", chapter).putInt("$id.ms", position).apply()
  }

  fun stop() {
    if (media != null) remember()
    media?.release()
    media = null
    playing = false
    bookId = null
  }

  /** A short sample, outside any book. */
  fun sample(file: File) {
    stop()
    val m = MediaPlayer()
    runCatching {
      m.setDataSource(file.path)
      m.prepare()
      m.setOnCompletionListener { it.release(); if (media === m) media = null }
      media = m
      m.start()
    }.onFailure { m.release() }
  }
}
