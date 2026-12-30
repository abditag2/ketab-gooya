package android.content

import java.io.File
import java.io.InputStream

/** Only the app's bundled files. */
class Context(val assets: Assets)

class Assets(private val dir: File) {
  fun open(name: String): InputStream = File(dir, name).inputStream()
}
