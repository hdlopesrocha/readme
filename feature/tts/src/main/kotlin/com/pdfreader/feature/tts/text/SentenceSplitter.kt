package com.pdfreader.feature.tts.text

/**
 * Sentence segmentation for English and Portuguese text. Handles common abbreviations
 * (Mr., Dr., p. ex., e.g., i.e., art., fig.), initials, decimal numbers and numbered list
 * markers so that "1. First item" or "e.g. something" is not split incorrectly.
 * Ranges are trimmed of surrounding whitespace and cover the text in order.
 */
object SentenceSplitter {

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "dra", "prof", "profa", "sr", "sra", "srs", "st", "vs", "etc",
        "e.g", "i.e", "p.ex", "fig", "figs", "art", "arts", "no", "nr", "vol", "vols", "pp", "p",
        "ch", "cap", "sec", "secç", "seç", "al", "ed", "eds", "cf", "approx", "inc", "ltd", "jr",
        "eng", "dept", "univ", "aprox", "ex", "pág", "pag",
        "eq", "eqs", "ref", "refs", "sec", "secs", "tab", "tabs", "nos", "n.º", "nº", "rev",
        "min", "max", "tel", "fax", "resp", "viz", "ca", "u.s", "u.k", "u.s.a", "ph.d", "a.m", "p.m",
    )
    private const val TERMINATORS = ".!?…"
    private const val CLOSERS = "\"”’')]}»"
    private const val OPENERS = "\"“'‘([«¿¡"

    fun split(text: String): List<IntRange> {
        val result = ArrayList<IntRange>()
        val n = text.length
        if (text.isBlank()) return result
        var sentenceStart = skipWhitespace(text, 0)
        var i = 0
        while (i < n) {
            val c = text[i]
            if (c !in TERMINATORS) {
                i++
                continue
            }
            var j = i + 1
            while (j < n && text[j] in TERMINATORS) j++
            var k = j
            while (k < n && text[k] in CLOSERS) k++
            val followedByBreak = k >= n || text[k].isWhitespace()
            if (!followedByBreak) {
                i = j
                continue
            }
            val nextNonSpace = skipWhitespace(text, k).takeIf { it < n }
            var boundary = nextNonSpace == null || text[nextNonSpace].isUpperCase() || text[nextNonSpace].isDigit() ||
                text[nextNonSpace] in OPENERS
            if (boundary && c == '.') {
                var t = i - 1
                while (t >= sentenceStart && (text[t].isLetterOrDigit() || text[t] == '.')) t--
                val token = text.substring(t + 1, i).lowercase().trim('.')
                val startsSentence = t + 1 == sentenceStart
                if (token.isNotEmpty()) {
                    if (token in ABBREVIATIONS) boundary = false
                    else if (token.length == 1 && token[0].isLetter()) boundary = false
                    else if (token.contains('.') && token.split('.').all { part -> part.isNotEmpty() && part.length <= 2 }) {
                        // Dotted acronyms / initialisms such as U.S., U.K., Ph.D., a.m.: part of a phrase.
                        boundary = false
                    } else if (token.all { it.isDigit() }) {
                        // "1. Item" at the start of a sentence is a list marker, not a full stop;
                        // "2.5" (digit after dot) is a decimal number.
                        if (startsSentence) boundary = false
                        if (nextNonSpace != null && nextNonSpace == i + 1 && text[nextNonSpace].isDigit()) boundary = false
                        if (i >= 2 && text[i - 1].isDigit() && text[i - 2].isDigit() && nextNonSpace != null && text[nextNonSpace].isDigit()) boundary = false
                    }
                }
                if (i > 0 && text[i - 1].isDigit() && nextNonSpace != null && nextNonSpace == i + 1 && text[nextNonSpace].isDigit()) {
                    boundary = false
                }
            }
            if (boundary) {
                val end = trimEnd(text, sentenceStart, k)
                if (end > sentenceStart) result.add(sentenceStart until end)
                sentenceStart = skipWhitespace(text, k)
                i = sentenceStart
                continue
            }
            i = j
        }
        val end = trimEnd(text, sentenceStart, n)
        if (end > sentenceStart) result.add(sentenceStart until end)
        // Safety: if no range was produced for non-blank text, return the whole trimmed text.
        return result
    }

    private fun skipWhitespace(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun trimEnd(text: String, start: Int, endExclusive: Int): Int {
        var e = endExclusive.coerceAtMost(text.length)
        while (e > start && text[e - 1].isWhitespace()) e--
        return e
    }
}
