package app.ketabgooya.voice

import java.io.File

/** Whoever reads the book aloud, as 24 kHz mono samples. */
interface Narrator : AutoCloseable {
  /** What prepares the text for this voice. */
  val front: FrontEnd

  /** Says one utterance. [before] and [after]: what stands around it in its paragraph. */
  fun speak(text: String, before: String = "", after: String = ""): FloatArray

  /** One word alone with these [signs], for somebody who asks how it is said. Also from another thread, while a book is being made. */
  fun word(written: String, signs: List<Int>): FloatArray

  companion object {
    /** The voice whose files are in [dir]: [BigVoice], or the older and faster [Voice]. */
    fun open(dir: File, front: FrontEnd, threads: Int): Narrator = if (File(dir, "big_voice.onnx").exists()) BigVoice(dir, front, threads) else Voice(dir, front, threads)
  }
}
