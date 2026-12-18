package com.pdfreader.core.common.text

import com.pdfreader.core.common.model.SnippetSegment
import java.text.Normalizer
import java.util.Locale

object TextNormalizer {

    private val whitespace = Regex("\\s+")

    /** Collapses every whitespace run (including newlines) into a single space and trims. */
    fun collapseWhitespace(text: String): String = whitespace.replace(text, " ").trim()

    private val combiningMarks = Regex("\\p{M}+")

    /** Removes diacritics: "Capítulo" -> "Capitulo". */
    fun stripDiacritics(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return combiningMarks.replace(decomposed, "")
    }

    /**
     * Normalised form used for indexing and fallback matching: lower-case, without
     * diacritics, whitespace collapsed. The FTS5 unicode61 tokenizer with
     * remove_diacritics behaves equivalently for accented Latin text.
     */
    fun normalizeSearchText(text: String): String =
        collapseWhitespace(stripDiacritics(text).lowercase(Locale.ROOT))

    /** Removes control characters except common whitespace, which is turned into spaces. */
    fun sanitizeControlChars(text: String): String = buildString(text.length) {
        for (ch in text) {
            when {
                ch == '\n' || ch == '\r' || ch == '\t' -> append(' ')
                ch.code < 0x20 || ch.code == 0x7F || ch == '\u00AD' -> Unit
                else -> append(ch)
            }
        }
    }

    /**
     * Normalised form stored in search_entries.searchableText and used for fallback
     * matching: lower-case, no diacritics, every non-alphanumeric character turned into a
     * single space. Words are therefore separated by exactly one space (phrase queries
     * match across punctuation in the original text).
     */
    fun normalizeForIndex(text: String): String = normalizeForMatch(text)

    /** Normalises a title for comparison: lowercase, no diacritics, alphanumerics only. */
    fun normalizeForMatch(text: String): String {
        val base = stripDiacritics(text).lowercase(Locale.ROOT)
        return buildString {
            var lastSpace = false
            for (ch in base) {
                if (ch.isLetterOrDigit()) {
                    append(ch)
                    lastSpace = false
                } else if (!lastSpace && isNotEmpty()) {
                    append(' ')
                    lastSpace = true
                }
            }
        }.trim()
    }
}

object SnippetParser {
    /**
     * Parses a snippet containing marker pairs (default `<b>` and `</b>`) into plain and
     * highlighted segments. Unbalanced markers are tolerated.
     */
    fun parse(snippet: String, open: String = "<b>", close: String = "</b>"): List<SnippetSegment> {
        if (snippet.isEmpty()) return emptyList()
        val segments = ArrayList<SnippetSegment>()
        var index = 0
        var highlighted = false
        val buffer = StringBuilder()

        fun flush() {
            if (buffer.isNotEmpty()) {
                segments.add(SnippetSegment(buffer.toString(), highlighted))
                buffer.setLength(0)
            }
        }

        while (index < snippet.length) {
            when {
                snippet.startsWith(open, index) -> {
                    flush()
                    highlighted = true
                    index += open.length
                }
                snippet.startsWith(close, index) -> {
                    flush()
                    highlighted = false
                    index += close.length
                }
                else -> {
                    buffer.append(snippet[index])
                    index++
                }
            }
        }
        flush()
        return segments
    }
}
