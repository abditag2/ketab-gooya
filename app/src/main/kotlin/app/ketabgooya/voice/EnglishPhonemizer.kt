// Derived from https://github.com/mallahyari/tiny-ava (Apache-2.0). Modified for Ketab Gooya.
package app.ketabgooya.voice

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

/**
 * Lightweight pure-Kotlin English phonemizer backed by tiny-voca's Apache-2.0 lexicon (`lexicon_en.tsv`)
 * + morphological suffix rules + clean letter-to-sound fallback, written in the sounds of Persian.
 */
class EnglishPhonemizer(private val lexicon: Map<String, String>) {
    companion object {
        /** English sounds as a Persian reader says them. */
        private val PERSIAN = mapOf(
            "p" to "p", "b" to "b", "t" to "t", "d" to "d", "k" to "k", "ɡ" to "g", "f" to "f", "v" to "v", "θ" to "t", "ð" to "d",
            "s" to "s", "z" to "z", "ʃ" to "S", "ʒ" to "Z", "h" to "h", "m" to "m", "n" to "n", "ŋ" to "ng", "l" to "l", "ɹ" to "r",
            "j" to "y", "w" to "v", "tʃ" to "C", "dʒ" to "j", "ɾ" to "t", "ʔ" to "t",
            "ə" to "e", "ɐ" to "e", "ɚ" to "er", "ᵻ" to "i", "ɪ" to "i", "i" to "i", "iː" to "i", "ɛ" to "e", "æ" to "a", "ʌ" to "A",
            "ɑː" to "A", "ɔ" to "o", "ɔː" to "o", "ʊ" to "u", "uː" to "u", "ɜː" to "er", "eɪ" to "ey", "aɪ" to "Ay", "ɔɪ" to "oy",
            "oʊ" to "o", "aʊ" to "Ao", "iə" to "iye", "oː" to "o", "ɑːɹ" to "Ar", "ɔːɹ" to "or", "oːɹ" to "or", "ɪɹ" to "ir",
            "ɛɹ" to "er", "ʊɹ" to "ur", "aɪɚ" to "Ayer", "aɪə" to "Aye", "əl" to "el", "n̩" to "en",
        )

        fun persianSounds(ipa: String): String {
            val s = ipa.split(' ').joinToString("") { PERSIAN[it.trim('ˈ', 'ˌ')].orEmpty() }.replace("rr", "r")
            return when {
                s.isEmpty() -> s
                s[0] in "aAeoiu" -> "?$s"
                s[0] == 's' && s.length > 1 && s[1] !in "aAeoiuy" -> "?e$s"  // Persian words do not start with st, sp, sk
                else -> s
            }
        }

        private val LETTER_NAMES = mapOf(
            'a' to "ˈeɪ", 'b' to "b ˈiː", 'c' to "s ˈiː", 'd' to "d ˈiː", 'e' to "ˈiː",
            'f' to "ˈɛ f", 'g' to "dʒ ˈiː", 'h' to "ˈeɪ tʃ", 'i' to "ˈaɪ", 'j' to "dʒ ˈeɪ",
            'k' to "k ˈeɪ", 'l' to "ˈɛ l", 'm' to "ˈɛ m", 'n' to "ˈɛ n", 'o' to "ˈoʊ",
            'p' to "p ˈiː", 'q' to "k j ˈuː", 'r' to "ˈɑːɹ", 's' to "ˈɛ s", 't' to "t ˈiː",
            'u' to "j ˈuː", 'v' to "v ˈiː", 'w' to "d ˈʌ b əl j uː", 'x' to "ˈɛ k s",
            'y' to "w ˈaɪ", 'z' to "z ˈiː",
        )

        fun loadFromAssets(context: Context): EnglishPhonemizer {
            val lex = HashMap<String, String>(130_000)
            context.assets.open("lexicon_en.tsv").use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab > 0) {
                            lex[line.substring(0, tab)] = line.substring(tab + 1)
                        }
                    }
                }
            }
            return EnglishPhonemizer(lex)
        }
    }

    /** Each clause of an English text in the Persian phonemes that [Pronouncer] writes. */
    fun clauses(rawText: String): List<String> {
        val spaced = normalizeEnglish(rawText)
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")  // CaptainPhoenix
            .replace(Regex("[_/@#]+"), " ")
        return spaced.split(Regex("[.,?!;:—…]")).map { clause ->
            Regex("[A-Za-z]+(?:'[A-Za-z]+)?|\\d+").findAll(clause).flatMap { m ->
                val word = m.value
                if (word[0].isDigit()) englishIntWords(word.toLongOrNull() ?: 0L).split(" ") else listOf(word)
            }.filter { it.isNotBlank() }.map { persianSounds(lookupWord(it)) }.filter { it.isNotEmpty() }.joinToString(" ")
        }.filter { it.isNotEmpty() }
    }

    private fun lookupWord(word: String): String {
        val lower = word.lowercase(Locale.ROOT)
        lexicon[lower]?.let { return it }

        // Acronym / all-caps short word (2..4 letters, e.g. AI, USB, PDF, VPN, FT)
        if (word.length in 2..4 && word.all { it in 'A'..'Z' } && word.none { it in "AEIOU" } ||
            word in setOf("AI", "UI", "UX", "ID", "OS", "TV", "PC", "OK", "AD", "FT")
        ) {
            return lower.mapNotNull { LETTER_NAMES[it] }.joinToString(" ")
        }

        // Possessive / plural / tense morphology fallback
        if (lower.endsWith("'s")) {
            lexicon[lower.dropLast(2)]?.let { return "$it z" }
        }
        if (lower.endsWith("ies") && lower.length > 4) {
            lexicon[lower.dropLast(3) + "y"]?.let { return "$it z" }
        }
        if (lower.endsWith("es") && lower.length > 3) {
            lexicon[lower.dropLast(2)]?.let { return "$it ɪ z" }
        }
        if (lower.endsWith("s") && lower.length > 2) {
            lexicon[lower.dropLast(1)]?.let { return "$it z" }
        }
        if (lower.endsWith("ing") && lower.length > 5) {
            val stem = lower.dropLast(3)
            lexicon[stem]?.let { return "$it ɪ ŋ" }
            lexicon[stem + "e"]?.let { return "$it ɪ ŋ" }
        }
        if (lower.endsWith("ed") && lower.length > 4) {
            val stem = lower.dropLast(2)
            lexicon[stem]?.let { return "$it d" }
            lexicon[stem + "e"]?.let { return "$it d" }
        }
        if (lower.endsWith("ly") && lower.length > 4) {
            lexicon[lower.dropLast(2)]?.let { return "$it l i" }
        }

        // Clean rule-based letter-to-sound fallback for unseen names/handles (never drops words!)
        return ruleFallback(lower)
    }

    private fun ruleFallback(word: String): String {
        val out = mutableListOf<String>()
        var i = 0
        while (i < word.length) {
            val rem = word.substring(i)
            when {
                rem.startsWith("tion") -> { out.addAll(listOf("ʃ", "ə", "n")); i += 4 }
                rem.startsWith("ch") -> { out.add("tʃ"); i += 2 }
                rem.startsWith("sh") -> { out.add("ʃ"); i += 2 }
                rem.startsWith("th") -> { out.add("θ"); i += 2 }
                rem.startsWith("ph") -> { out.add("f"); i += 2 }
                rem.startsWith("ng") -> { out.add("ŋ"); i += 2 }
                rem.startsWith("ee") || rem.startsWith("ea") -> { out.add("iː"); i += 2 }
                rem.startsWith("oo") -> { out.add("uː"); i += 2 }
                rem.startsWith("ou") || rem.startsWith("ow") -> { out.add("aʊ"); i += 2 }
                rem.startsWith("ai") || rem.startsWith("ay") -> { out.add("eɪ"); i += 2 }
                rem.startsWith("ck") -> { out.add("k"); i += 2 }
                else -> {
                    val ch = word[i]
                    val mapped = when (ch) {
                        'a' -> "æ"; 'b' -> "b"; 'c' -> "k"; 'd' -> "d"; 'e' -> "ɛ"; 'f' -> "f"
                        'g' -> "ɡ"; 'h' -> "h"; 'i' -> "ɪ"; 'j' -> "dʒ"; 'k' -> "k"; 'l' -> "l"
                        'm' -> "m"; 'n' -> "n"; 'o' -> "ɑː"; 'p' -> "p"; 'q' -> "k"; 'r' -> "ɹ"
                        's' -> "s"; 't' -> "t"; 'u' -> "ʌ"; 'v' -> "v"; 'w' -> "w"; 'x' -> "k s"
                        'y' -> "j"; 'z' -> "z"
                        else -> null
                    }
                    if (mapped != null) out.add(mapped)
                    i++
                }
            }
        }
        return out.joinToString(" ")
    }

    private fun normalizeEnglish(text: String): String {
        return text
            .replace('’', '\'').replace('‘', '\'')
            .replace('“', '"').replace('”', '"')
            .replace("–", "—").replace("...", "…")
            .replace(Regex("(\\d+)\\s*%")) { "${englishIntWords(it.groupValues[1].toLongOrNull() ?: 0L)} percent" }
            .trim()
    }

    private fun englishIntWords(n: Long): String {
        if (n == 0L) return "zero"
        if (n < 0L) return "minus " + englishIntWords(-n)
        if (n >= 1_000_000L) return n.toString().map { englishIntWords((it - '0').toLong()) }.joinToString(" ")
        val ones = arrayOf("", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        fun under1000(x: Int): String {
            val parts = mutableListOf<String>()
            if (x >= 100) parts.add("${ones[x / 100]} hundred")
            val r = x % 100
            if (r in 1..19) parts.add(ones[r])
            else if (r >= 20) {
                parts.add(tens[r / 10])
                if (r % 10 > 0) parts.add(ones[r % 10])
            }
            return parts.joinToString(" ")
        }
        val parts = mutableListOf<String>()
        if (n >= 1000) parts.add("${under1000((n / 1000).toInt())} thousand")
        if (n % 1000 > 0) parts.add(under1000((n % 1000).toInt()))
        return parts.joinToString(" ")
    }
}
