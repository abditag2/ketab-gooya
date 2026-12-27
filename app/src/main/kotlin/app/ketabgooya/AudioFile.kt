package app.ketabgooya

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/** Writes speech to an .m4a file (AAC, mono, 64 kbit/s: about 28 MB per hour). */
class AudioFile(private val file: File, private val sampleRate: Int) : AutoCloseable {
  private val part = File(file.path + ".part")
  private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
  private val muxer = MediaMuxer(part.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
  private val info = MediaCodec.BufferInfo()
  private var track = -1
  private var samples = 0L
  private var finished = false

  val seconds get() = samples.toDouble() / sampleRate

  init {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
    }
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    codec.start()
  }

  fun write(x: FloatArray) {
    var at = 0
    while (at < x.size) {
      val i = codec.dequeueInputBuffer(10_000)
      if (i >= 0) {
        val b = codec.getInputBuffer(i)!!
        val n = minOf(b.capacity() / 2, x.size - at)
        for (k in at until at + n) b.putShort((x[k].coerceIn(-1f, 1f) * 32767).toInt().toShort())
        codec.queueInputBuffer(i, 0, n * 2, samples * 1_000_000 / sampleRate, 0)
        samples += n
        at += n
      }
      drain(0)
    }
  }

  fun silence(ms: Int) = write(FloatArray(sampleRate * ms / 1000))

  private fun drain(waitUs: Long): Boolean {
    while (true) {
      val i = codec.dequeueOutputBuffer(info, waitUs)
      when {
        i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          track = muxer.addTrack(codec.outputFormat)
          muxer.start()
        }
        i < 0 -> return false
        else -> {
          if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(i)!!, info)
          codec.releaseOutputBuffer(i, false)
          if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
      }
    }
  }

  /** Completes the file. Closing without this leaves nothing behind. */
  fun finish() {
    var i: Int
    do {
      i = codec.dequeueInputBuffer(10_000)
      drain(0)
    } while (i < 0)
    codec.queueInputBuffer(i, 0, 0, samples * 1_000_000 / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    val deadline = System.nanoTime() + 10_000_000_000
    while (!drain(10_000)) check(System.nanoTime() < deadline) { "the audio encoder did not finish" }
    muxer.stop()
    finished = part.renameTo(file)
    check(finished) { "could not save ${file.name}" }
  }

  override fun close() {
    runCatching { codec.stop() }
    codec.release()
    runCatching { muxer.release() }
    if (!finished) part.delete()
  }

  companion object {
    /** Seconds the file takes when it is joined with others: whole AAC frames. */
    fun length(file: File): Double {
      val x = MediaExtractor()
      try {
        x.setDataSource(file.path)
        x.selectTrack(0)
        var last = 0L
        while (x.sampleTime >= 0) {
          last = x.sampleTime
          x.advance()
        }
        return last / 1e6 + 1024.0 / x.getTrackFormat(0).getInteger(MediaFormat.KEY_SAMPLE_RATE)
      } finally {
        x.release()
      }
    }

    /** Puts files made here one after another, without encoding them again. */
    fun join(files: List<File>, out: File) {
      val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      try {
        val buffer = ByteBuffer.allocate(1 shl 18)
        val info = MediaCodec.BufferInfo()
        var track = -1
        var start = 0L
        for (f in files) {
          val x = MediaExtractor()
          try {
            x.setDataSource(f.path)
            x.selectTrack(0)
            val format = x.getTrackFormat(0)
            if (track < 0) {
              track = muxer.addTrack(format)
              muxer.start()
            }
            val frame = 1024L * 1_000_000 / format.getInteger(MediaFormat.KEY_SAMPLE_RATE)  // an AAC frame
            var last = 0L
            while (true) {
              val n = x.readSampleData(buffer, 0)
              if (n < 0) break
              last = x.sampleTime
              info.set(0, n, start + last, MediaCodec.BUFFER_FLAG_KEY_FRAME)
              muxer.writeSampleData(track, buffer, info)
              x.advance()
            }
            start += last + frame
          } finally {
            x.release()
          }
        }
        muxer.stop()
      } finally {
        muxer.release()
      }
    }
  }
}

/**
 * A chapter's audio, made in takes: short files that outlive a stop of the work, and are one file in the end.
 * Android gives work in the background only about ten minutes at a time, which is less than a long chapter needs.
 */
class Takes(private val file: File, private val sampleRate: Int) : AutoCloseable {
  private val notes = File(file.path + ".takes")  // the length so far, then the text, a line for each sentence
  private val done = mutableListOf<File>()
  private var before = 0.0
  private var now: AudioFile? = null

  /** The sentences that are in the takes already. */
  val text: String
  val lines get() = text.count { it == '\n' }
  val length get() = now?.seconds ?: 0.0  // of this take
  val seconds get() = before + length

  init {
    val saved = if (notes.exists()) notes.readText() else ""
    val (count, length) = (saved.substringBefore('\n').split(' ') + listOf("", "")).let { (it[0].toIntOrNull() ?: 0) to (it[1].toDoubleOrNull() ?: 0.0) }
    val files = List(count, ::take)
    if (count > 0 && files.all { it.exists() }) {
      done += files
      before = length
      text = saved.substringAfter('\n')
    } else text = ""
  }

  private fun take(i: Int) = File(file.path + ".$i")
  private fun out() = now ?: AudioFile(take(done.size), sampleRate).also { now = it }

  fun write(x: FloatArray) = out().write(x)
  fun silence(ms: Int) = out().silence(ms)

  /** Ends a take. [text] is that of all takes. */
  fun keep(text: String) {
    end()
    val part = File(notes.path + ".part")
    part.writeText("${done.size} $before\n$text")
    check(part.renameTo(notes)) { "could not save ${notes.name}" }
  }

  private fun end() {
    val out = now ?: return
    out.finish()
    out.close()
    now = null
    done += take(done.size)
    before += AudioFile.length(done.last())
  }

  fun finish() {
    end()
    val part = File(file.path + ".part")
    AudioFile.join(done, part)
    check(part.renameTo(file)) { "could not save ${file.name}" }
    notes.delete()
    done.forEach { it.delete() }
  }

  override fun close() {
    now?.close()
  }
}
