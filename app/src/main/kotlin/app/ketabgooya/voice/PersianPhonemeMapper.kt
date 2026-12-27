// Derived from https://github.com/mallahyari/tiny-ava (Apache-2.0). Modified for Ketab Gooya.
package app.ketabgooya.voice

/** The byte alphabet of the pronunciation model, and the cutting of text into clauses. */
object PersianPhonemeMapper {
    fun byt5Encode(text: String): LongArray {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = LongArray(bytes.size + 1)
        for (i in bytes.indices) out[i] = (bytes[i].toInt() and 0xFF) + 3L
        out[bytes.size] = 1L
        return out
    }

    fun byt5Decode(ids: List<Int>): String {
        val raw = ByteArray(ids.size)
        var n = 0
        for (id in ids) {
            if (id in 3..258) raw[n++] = (id - 3).toByte()
        }
        return String(raw, 0, n, Charsets.UTF_8).trim()
    }

    private val MARKS = Regex("[,.?!;:\"'()—…،؟؛«»]")

    /** The text between punctuation marks. */
    fun clauses(text: String): List<String> = text.split(MARKS).map { it.trim() }.filter { it.isNotEmpty() }
}
