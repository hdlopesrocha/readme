package com.pdfreader.core.common.text

/**
 * Builds safe FTS5 MATCH expressions and LIKE patterns from user input. Every term is
 * reduced to letters/digits of the normalised index form, so FTS5 operators and syntax
 * characters typed by the user can never break or inject into the query. Normal queries
 * require all terms (prefix match on the final term, useful while typing); phrase mode
 * (explicit quotes or the phrase toggle) emits a single quoted phrase.
 */
object SearchQueryBuilder {
    data class ParsedQuery(
        val terms: List<String>,
        val phraseMode: Boolean,
        /** FTS5 MATCH expression, or null when there are no usable terms. */
        val ftsMatch: String?,
        /** LIKE patterns (for the non-FTS fallback), already escaped for ESCAPE '\'. */
        val likePatterns: List<String>,
        /** Normalised phrase text used for phrase boosts and snippets. */
        val phrase: String,
    )

    fun parse(rawQuery: String, phraseModeRequested: Boolean = false): ParsedQuery? {
        val raw = rawQuery.trim()
        if (raw.isEmpty()) return null
        val quoted = raw.length > 2 && raw.startsWith("\"") && raw.endsWith("\"")
        val phraseMode = phraseModeRequested || quoted
        val inner = if (quoted) raw.substring(1, raw.length - 1) else raw
        val terms = TextNormalizer.normalizeForIndex(inner)
            .split(' ')
            .filter { it.isNotEmpty() }
            .distinct()
        if (terms.isEmpty()) return null
        val phrase = terms.joinToString(" ")
        val ftsMatch = if (phraseMode) {
            "\"$phrase\""
        } else {
            terms.mapIndexed { index, term ->
                if (index == terms.lastIndex) "$term*" else term
            }.joinToString(" AND ")
        }
        val likePatterns = if (phraseMode) {
            listOf("%${escapeLike(phrase)}%")
        } else {
            terms.map { "%${escapeLike(it)}%" }
        }
        return ParsedQuery(terms, phraseMode, ftsMatch, likePatterns, phrase)
    }

    fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
