package com.pdfreader.core.common.text

/**
 * Builds a context snippet from an original text block with `<b>`/`</b>` markers around
 * matches. Matching is case- and diacritic-insensitive: the original text is folded
 * character by character with an index map back to the original string, so the snippet
 * keeps the original casing and accents while highlighting still works for "capitulo"
 * matching "Capítulo". Word starts are matched, allowing prefix matches (e.g. search term
 * "introduc" highlights "Introdução").
 */
object SearchSnippetBuilder {

    fun build(
        original: String,
        rawTerms: List<String>,
        maxLength: Int = 180,
        contextBefore: Int = 50,
    ): String {
        val clean = TextNormalizer.collapseWhitespace(original).replace("<b>", "").replace("</b>", "")
        if (clean.isEmpty()) return ""
        val terms = rawTerms.map { TextNormalizer.normalizeSearchText(it) }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return truncate(clean, maxLength)

        val folded = StringBuilder()
        val map = ArrayList<Int>(clean.length)
        for (i in clean.indices) {
            val c = clean[i]
            if (c.isLetterOrDigit()) {
                val norm = TextNormalizer.stripDiacritics(c.toString()).lowercase(java.util.Locale.ROOT)
                for (ch in norm) {
                    folded.append(ch)
                    map.add(i)
                }
            } else {
                // Keep a separator so word-start boundaries still work across punctuation.
                folded.append(' ')
                map.add(i)
            }
        }
        val foldedString = folded.toString()

        val ranges = ArrayList<IntRange>()
        for (term in terms) {
            var from = 0
            while (from <= foldedString.length - term.length) {
                val p = foldedString.indexOf(term, from)
                if (p < 0) break
                val startsAtWord = p == 0 || !foldedString[p - 1].isLetterOrDigit()
                if (startsAtWord) {
                    // Highlight the full word so prefix matches (e.g. "increm" -> "Incremental") are readable.
                    var end = p + term.length
                    while (end < foldedString.length && foldedString[end].isLetterOrDigit()) end++
                    ranges.add(p until end)
                }
                from = p + 1
            }
        }
        val merged = mergeRanges(ranges)
        if (merged.isEmpty()) return truncate(clean, maxLength)

        val firstOriginal = map[merged.first().first.coerceIn(0, map.size - 1)]
        var windowStart = (firstOriginal - contextBefore).coerceAtLeast(0)
        if (windowStart + maxLength > clean.length) {
            windowStart = (clean.length - maxLength).coerceAtLeast(0)
        }
        val windowEnd = (windowStart + maxLength).coerceAtMost(clean.length)

        val out = StringBuilder()
        if (windowStart > 0) out.append('…')
        var cursor = windowStart
        for (range in merged) {
            if (range.last >= foldedString.length) continue
            val oStart = map[range.first.coerceIn(0, map.size - 1)]
            val oEnd = (map[range.last.coerceIn(0, map.size - 1)] + 1).coerceAtMost(clean.length)
            if (oEnd <= windowStart || oStart >= windowEnd) continue
            val s = oStart.coerceAtLeast(windowStart)
            val e = oEnd.coerceAtMost(windowEnd)
            if (e <= cursor) continue
            val highlightStart = maxOf(s, cursor)
            if (highlightStart > cursor) out.append(clean, cursor, highlightStart)
            out.append("<b>").append(clean, highlightStart, e).append("</b>")
            cursor = e
        }
        if (cursor < windowEnd) out.append(clean, cursor, windowEnd)
        if (windowEnd < clean.length) out.append('…')
        return out.toString()
    }

    private fun mergeRanges(ranges: List<IntRange>): List<IntRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.sortedBy { it.first }
        val merged = ArrayList<IntRange>()
        var current = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            current = if (next.first <= current.last + 1) {
                current.first..maxOf(current.last, next.last)
            } else {
                merged.add(current)
                next
            }
        }
        merged.add(current)
        return merged
    }

    private fun truncate(text: String, maxLength: Int): String =
        if (text.length <= maxLength) text else text.take((maxLength - 1).coerceAtLeast(0)) + "…"
}

/** Builds search index entries from persisted text blocks. */
object SearchEntries {
    fun forBlocks(
        documentId: String,
        pageIndex: Int,
        blocks: List<com.pdfreader.core.common.model.TextBlock>,
    ): List<com.pdfreader.core.common.model.SearchEntry> =
        blocks.filter { it.text.isNotBlank() }.map { block ->
            com.pdfreader.core.common.model.SearchEntry(
                documentId = documentId,
                pageIndex = block.pageIndex,
                sectionId = block.sectionId,
                blockId = block.id,
                originalText = block.text,
                searchableText = TextNormalizer.normalizeForIndex(block.text),
                orderIndex = block.orderIndex,
            )
        }
}
