package app.tremolo.shared.i18n

import java.util.Locale

/**
 * Translates the app's English texts with a dictionary keyed by the English text itself.
 *
 * English is what the code is written in and what is stored (event names, test names,
 * recording labels), so stored data never needs converting: translation happens only at
 * the moment a text is shown. A key may contain `{}` where the app fills in a value, e.g.
 * "Trial running until {}"; the same number of `{}` in the translation says where each
 * value goes (or `{1}`, `{2}` to reorder). Filled-in values are translated too when they
 * are themselves in the dictionary, which is how a stored "Tremor bad" inside
 * "Logged: Tremor bad" comes out translated.
 *
 * Anything without a translation is shown in English, so a missing entry is never a crash.
 */
class Translator(entries: Map<String, String>, private val rightToLeft: Boolean = false) {
    private class Template(val regex: Regex, val translation: String, val literalLetters: Int)

    private val exact = HashMap<String, String>()
    private val templates: List<Template>
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 2000
    }

    /** Called with each text that had no translation; used to find gaps while testing. */
    var onMiss: ((String) -> Unit)? = null

    init {
        val list = ArrayList<Template>()
        for ((rawKey, rawValue) in entries) {
            // Surrounding space is put back around the result, so it is not part of the match.
            val key = rawKey.trim()
            val value = rawValue.trim()
            if (!key.contains(PLACEHOLDER)) {
                exact[key] = value
                continue
            }
            val letters = key.replace(PLACEHOLDER, "").count { it.isLetter() }
            // With too little fixed text a template would match almost anything.
            if (letters < MIN_LITERAL_LETTERS) continue
            val pattern = key.split(PLACEHOLDER).joinToString("(.*?)") { Regex.escape(it) }
            list += Template(Regex(pattern, RegexOption.DOT_MATCHES_ALL), value, letters)
        }
        // The most specific template wins.
        templates = list.sortedByDescending { it.literalLetters }
    }

    @Synchronized
    fun translate(text: String): String {
        if (text.isBlank()) return text
        cache[text]?.let { return it }
        val result = translateUncached(text).let { if (rightToLeft) isolateLeftToRight(it) else it }
        cache[text] = result
        return result
    }

    private fun translateUncached(text: String): String {
        val core = text.trim()
        val lead = text.substring(0, text.indexOf(core))
        val trail = text.substring(lead.length + core.length)
        lookup(core)?.let { return lead + it + trail }
        // Texts put together from several lines are translated line by line.
        if (core.contains('\n')) {
            val lines = core.split('\n')
            val translated = lines.map { line -> if (line.isBlank()) line else lookupTrimmed(line) ?: line }
            if (translated != lines) return lead + translated.joinToString("\n") + trail
        }
        onMiss?.invoke(text)
        return text
    }

    private fun lookupTrimmed(line: String): String? {
        val core = line.trim()
        return lookup(core)?.let { line.replace(core, it) }
    }

    private fun lookup(core: String): String? {
        exact[core]?.let { return it }
        for (template in templates) {
            val match = template.regex.matchEntire(core) ?: continue
            // A filled-in value can be a known text or template itself ("7 days", "Tremor bad").
            val values = match.groupValues.drop(1).map { value -> translateValue(value, core.length) }
            return fill(template.translation, values)
        }
        return null
    }

    private fun translateValue(value: String, coreLength: Int): String {
        val inner = value.trim()
        if (inner.isEmpty() || inner.length >= coreLength) return value
        lookup(inner)?.let { return value.replace(inner, it) }
        // A number with its unit behind it, such as "4.2 percentage points".
        val number = NUMBER_PREFIX.find(inner) ?: return value
        val unit = inner.substring(number.range.last + 1).trim()
        if (unit.isEmpty()) return value
        return lookup(unit)?.let { value.replace(unit, it) } ?: value
    }

    private fun fill(translation: String, values: List<String>): String {
        var next = 0
        return FILL.replace(translation) { found ->
            val index = found.groupValues[1].toIntOrNull()?.minus(1) ?: next++
            Regex.escapeReplacement(values.getOrElse(index) { "" })
        }
    }

    companion object {
        private const val PLACEHOLDER = "{}"
        private const val MIN_LITERAL_LETTERS = 4
        private val FILL = Regex("""\{(\d*)\}""")
        private val NUMBER_PREFIX = Regex("""^[\d.,]+""")

        private const val LEFT_TO_RIGHT_ISOLATE = '\u2066'
        private const val POP_ISOLATE = '\u2069'
        // The Arabic comma, semicolon and question mark count as "common" script, so they are named.
        // Direction marks end a stretch as well: Arabic dates come with them between the numbers
        // ("11<mark>/12<mark>/2026"), and each number then keeps the place those marks give it.
        private val LEFT_TO_RIGHT_RUN = Regex("""[^\p{IsArabic}\p{IsHebrew}\n\u060C\u061B\u061F\u200E\u200F\u061C]+""")
        private const val SENTENCE_MARKS = ":;,.!?/\u060C\u061B\u061F\u2026\u00B7\u2022*\""

        /**
         * In a text that runs right to left, a stretch of numbers, units and Latin letters is
         * kept together in its own order. Without this "8–12" is shown as "12–8", "4 d 18 h" as
         * "d 18 h 4" and "°/s" as "s/°". Punctuation and brackets at the edges of a stretch stay
         * with the surrounding sentence.
         */
        fun isolateLeftToRight(text: String): String {
            if (text.indexOf(LEFT_TO_RIGHT_ISOLATE) >= 0) return text
            return LEFT_TO_RIGHT_RUN.replace(text) { match -> Regex.escapeReplacement(isolateRun(match.value)) }
        }

        private fun isolateRun(run: String): String {
            var start = 0
            var end = run.length
            fun atEdge(c: Char) = c.isWhitespace() || c in SENTENCE_MARKS
            while (true) {
                while (start < end && atEdge(run[start])) start++
                while (end > start && atEdge(run[end - 1])) end--
                if (start >= end) return run
                val open = unmatchedBrackets(run, start, end)
                when {
                    start in open -> start++
                    end - 1 in open -> end--
                    else -> break
                }
            }
            val core = run.substring(start, end)
            if (core.none { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }) return run
            return run.substring(0, start) + LEFT_TO_RIGHT_ISOLATE + core + POP_ISOLATE + run.substring(end)
        }

        /** Positions of round brackets between [start] and [end] that have no partner there. */
        private fun unmatchedBrackets(text: String, start: Int, end: Int): Set<Int> {
            val alone = HashSet<Int>()
            val opened = ArrayDeque<Int>()
            for (i in start until end) {
                when (text[i]) {
                    '(' -> opened.addLast(i)
                    ')' -> if (opened.isEmpty()) alone += i else opened.removeLast()
                }
            }
            alone += opened
            return alone
        }
    }
}

/** Loads the dictionaries packaged with the app and picks the one for the current language. */
object Translations {
    /** Languages the app can show, English first. */
    val languages = listOf("en", "nl", "fr", "de", "es", "it", "pt", "ja", "ko", "zh", "ar")

    /** Languages written from right to left. */
    private val rightToLeft = setOf("ar")

    /** Set once at start-up in debug builds to log texts that still lack a translation. */
    @Volatile
    var onMiss: ((String) -> Unit)? = null

    @Volatile
    private var current: Pair<String, Translator?>? = null

    /** The translator for [language], or null for English and for languages without a dictionary. */
    fun forLanguage(language: String): Translator? {
        current?.takeIf { it.first == language }?.let { return it.second }
        val translator = if (language == "en" || language !in languages) {
            null
        } else {
            Translations::class.java.getResourceAsStream("/i18n/$language.tsv")?.use { stream ->
                Translator(parse(stream.bufferedReader(Charsets.UTF_8).readLines()), language in rightToLeft)
                    .also { it.onMiss = onMiss }
            }
        }
        current = language to translator
        return translator
    }

    /** Lines of "English<TAB>translation"; `\n` stands for a line break, `#` starts a comment. */
    fun parse(lines: List<String>): Map<String, String> = buildMap {
        for (line in lines) {
            if (line.startsWith("#") || !line.contains('\t')) continue
            val (key, value) = line.split('\t', limit = 2)
            put(key.replace("\\n", "\n"), value.replace("\\n", "\n"))
        }
    }
}

/** [text] in the language the app is currently shown in; English when there is no translation. */
fun tr(text: String): String =
    Translations.forLanguage(Locale.getDefault().language)?.translate(text) ?: text
