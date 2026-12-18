package com.pdfreader.feature.documentstructure.analysis

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.ExtractedTextLine
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.SectionSource
import com.pdfreader.core.common.model.TocEntry
import com.pdfreader.core.common.text.TextNormalizer
import kotlin.math.abs
import kotlin.math.ceil

data class DocumentStyleProfile(
    val bodyFontSize: Float = 11f,
    val headingSizes: List<Float> = emptyList(),
)

data class PageLines(
    val pageIndex: Int,
    val widthPoints: Float,
    val heightPoints: Float,
    val lines: List<ExtractedTextLine>,
)

data class AnalyzedBlock(
    val pageIndex: Int,
    val orderIndex: Int,
    val text: String,
    val type: BlockType,
    val bounds: PageRect,
    val fontSize: Float?,
    val fontName: String?,
    val bold: Boolean,
)

data class HeadingCandidate(
    val pageIndex: Int,
    val orderIndex: Int,
    val text: String,
    val level: Int,
    val fontSize: Float,
    val bold: Boolean,
) {
    /** Ordering key within a page. */
    val seq: Float get() = orderIndex.toFloat()
}

data class EdgeCandidate(
    val orderIndex: Int,
    val normalizedText: String,
    val rawText: String,
)

data class PageAnalysis(
    val pageIndex: Int,
    val blocks: List<AnalyzedBlock>,
    val headingCandidates: List<HeadingCandidate>,
    val edgeCandidates: List<EdgeCandidate>,
    val title: String?,
)

data class RetypeBlock(val pageIndex: Int, val orderIndex: Int, val newType: BlockType)

data class SectionDraft(
    val title: String,
    val level: Int,
    val startPage: Int,
    val endPage: Int,
    val parentIndex: Int?,
    val orderIndex: Int,
    val source: SectionSource,
)

data class DocumentStructureResult(
    val sections: List<SectionDraft>,
    val retypeBlocks: List<RetypeBlock>,
    /** (pageIndex, orderIndex) of edge-zone blocks confirmed as headers/footers. */
    val headerFooterBlocks: List<Pair<Int, Int>> = emptyList(),
    val title: String?,
)

/**
 * Pure-Kotlin structure recognition. The analyser never depends on Android APIs so every
 * heuristic is unit-testable. It combines font size and weight, spatial position, vertical
 * spacing, centring, numbering/keyword patterns (English and Portuguese), edge-zone
 * analysis and the PDF outline to classify lines into blocks and headings.
 */
class TextStructureAnalyzer {

    fun buildProfile(pages: List<PageLines>): DocumentStyleProfile {
        val weights = HashMap<Float, Float>()
        for (page in pages) {
            for (line in page.lines) {
                val chars = line.text.count { it.isLetterOrDigit() }
                if (chars < 3) continue
                val size = line.fontSize.coerceIn(4f, 96f)
                val bucket = (Math.round(size * 2f) / 2f)
                weights[bucket] = (weights[bucket] ?: 0f) + chars
            }
        }
        val body = weights.maxByOrNull { it.value }?.key ?: 11f
        val headingSizes = weights.keys.filter { it > body * 1.08f }.sortedDescending().take(4)
        return DocumentStyleProfile(bodyFontSize = body, headingSizes = headingSizes)
    }

    fun analyzePage(page: PageLines, profile: DocumentStyleProfile): PageAnalysis {
        val pageIndex = page.pageIndex
        val pageHeight = page.heightPoints.takeIf { it > 0f } ?: 842f
        val lines = page.lines.mapNotNull { raw ->
            val text = cleanText(raw.text)
            if (text.none { it.isLetterOrDigit() }) null
            else LineInfo(raw, text, (raw.fontSize.coerceAtLeast(6f) * 1.22f) / pageHeight, 0)
        }
        if (lines.isEmpty()) {
            return PageAnalysis(pageIndex, emptyList(), emptyList(), emptyList(), null)
        }

        val order = ReadingOrder.resolve(lines.map { it.line })
        val ordered = order.lines.map { ol ->
            val raw = ol.line
            LineInfo(raw, cleanText(raw.text), (raw.fontSize.coerceAtLeast(6f) * 1.22f) / pageHeight, ol.columnSide)
        }
        val n = ordered.size

        // Median vertical gap between consecutive lines of the same column.
        val gaps = ArrayList<Float>()
        for (i in 1 until n) {
            val a = ordered[i - 1]
            val c = ordered[i]
            if (a.columnSide != c.columnSide) continue
            val gap = c.line.bounds.top - a.line.bounds.bottom
            if (gap > -0.01f && gap < 0.12f) gaps.add(gap)
        }
        gaps.sort()
        val medianGap = if (gaps.isEmpty()) 0.004f else gaps[gaps.size / 2]

        // Right edge per column for short-line (end of paragraph) detection.
        val rightEdgeBySide = HashMap<Int, Float>()
        for (li in ordered) {
            if (isEdgeZone(li.line.bounds)) continue
            val cur = rightEdgeBySide[li.columnSide] ?: 0f
            if (li.line.bounds.right > cur) rightEdgeBySide[li.columnSide] = li.line.bounds.right
        }

        // Heading eligibility per line (computed before edge-zone classification so that a
        // chapter title sitting in the top 6.5% of a page is not mistaken for a header).
        val eligible = BooleanArray(n)
        for (i in 0 until n) {
            val cur = ordered[i]
            val prev = ordered.getOrNull(i - 1)
            val next = ordered.getOrNull(i + 1)
            val gapBefore = if (prev != null && prev.columnSide == cur.columnSide) cur.line.bounds.top - prev.line.bounds.bottom else Float.MAX_VALUE
            val gapAfter = if (next != null && next.columnSide == cur.columnSide) next.line.bounds.top - cur.line.bounds.bottom else Float.MAX_VALUE
            val isolated = prev == null || next == null ||
                prev.columnSide != cur.columnSide || next.columnSide != cur.columnSide ||
                gapBefore > cur.heightNorm * 0.75f || gapAfter > cur.heightNorm * 0.75f
            val footnoteZone = cur.line.bounds.top >= 0.85f && cur.line.bounds.centerY < 0.935f
            val footnoteLike = footnoteZone && (
                FOOTNOTE_START.containsMatchIn(cur.text) || cur.line.fontSize <= profile.bodyFontSize * 0.88f
                )
            eligible[i] = !footnoteLike && isHeadingLine(cur.text, cur.line, profile, isolated)
        }

        val blocks = ArrayList<AnalyzedBlock>()
        val headings = ArrayList<HeadingCandidate>()
        val edgeCandidates = ArrayList<EdgeCandidate>()
        var pageTitle: String? = null
        var titleFontSize = 0f
        var paragraph: ParagraphBuilder? = null

        fun flushParagraph() {
            paragraph?.let { p ->
                blocks.add(p.build(pageIndex, blocks.size))
                paragraph = null
            }
        }

        var i = 0
        while (i < n) {
            val cur = ordered[i]
            val bounds = cur.line.bounds

            if (eligible[i]) {
                flushParagraph()
                val firstPattern = HeadingPatterns.classify(cur.text)
                val group = ArrayList<LineInfo>()
                group.add(cur)
                var j = i + 1
                while (j < n && group.size < 3) {
                    val nxt = ordered[j]
                    if (nxt.columnSide != cur.columnSide || !eligible[j]) break
                    if (abs(nxt.line.fontSize - cur.line.fontSize) > 0.6f) break
                    if (nxt.line.bold != cur.line.bold) break
                    val p = HeadingPatterns.classify(nxt.text)
                    if (p.matched && (p.number != null || p.keyword != HeadingKeyword.NONE)) break
                    if (firstPattern.number != null && p.number != null) break
                    val gap = nxt.line.bounds.top - group.last().line.bounds.bottom
                    if (gap > cur.heightNorm * 1.4f) break
                    group.add(nxt)
                    j++
                }
                val groupText = joinLines(group.map { it.text })
                val unionBounds = group.map { it.line.bounds }.reduce { a, c -> a.union(c) }
                val fontSize = group.maxOf { it.line.fontSize }
                val bold = group.any { it.line.bold }
                val fontName = group.mapNotNull { it.line.fontName }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                val pattern = HeadingPatterns.classify(groupText)

                val isTitle = pageTitle == null && pageIndex <= 2 && fontSize >= profile.bodyFontSize * 1.35f &&
                    groupText.length <= 140 && !pattern.matched && fontSize > titleFontSize
                if (isTitle) {
                    pageTitle = groupText
                    titleFontSize = fontSize
                    blocks.add(AnalyzedBlock(pageIndex, blocks.size, groupText, BlockType.TITLE, unionBounds, fontSize, fontName, bold))
                } else {
                    val level = pattern.levelHint ?: fontBasedLevel(fontSize, profile, bold)
                    val blockIndex = blocks.size
                    blocks.add(AnalyzedBlock(pageIndex, blockIndex, groupText, BlockType.HEADING, unionBounds, fontSize, fontName, bold))
                    headings.add(HeadingCandidate(pageIndex, blockIndex, groupText, level, fontSize, bold))
                }
                i = j
                continue
            }

            val topEdge = bounds.centerY <= 0.065f
            val bottomEdge = bounds.centerY >= 0.935f
            if (topEdge || bottomEdge) {
                flushParagraph()
                val type = if (topEdge) BlockType.HEADER else BlockType.FOOTER
                val blockIndex = blocks.size
                blocks.add(AnalyzedBlock(pageIndex, blockIndex, cur.text, type, bounds, cur.line.fontSize, cur.line.fontName, cur.line.bold))
                edgeCandidates.add(EdgeCandidate(blockIndex, normalizeEdgeText(cur.text), cur.text))
                i++
                continue
            }

            val footnoteMarker = FOOTNOTE_START.containsMatchIn(cur.text)
            val smallFont = cur.line.fontSize <= profile.bodyFontSize * 0.88f
            if (bounds.top >= 0.85f && (footnoteMarker || smallFont) && cur.text.length >= 2) {
                flushParagraph()
                val textBuilder = StringBuilder(cur.text)
                var lastBottom = bounds.bottom
                var k = i + 1
                while (k < n) {
                    val nx = ordered[k]
                    if (nx.columnSide != cur.columnSide || eligible[k]) break
                    if (nx.line.bounds.centerY >= 0.935f) break
                    val gap = nx.line.bounds.top - lastBottom
                    if (gap > cur.heightNorm * 1.2f) break
                    if (abs(nx.line.fontSize - cur.line.fontSize) > 0.8f) break
                    if (FOOTNOTE_START.containsMatchIn(nx.text) || isPageNumber(nx.text) || LIST_MARKER.containsMatchIn(nx.text)) break
                    appendJoined(textBuilder, nx.text)
                    lastBottom = nx.line.bounds.bottom
                    k++
                }
                val fnBounds = (i until k).map { ordered[it].line.bounds }.reduce { a, c -> a.union(c) }
                blocks.add(AnalyzedBlock(pageIndex, blocks.size, textBuilder.toString(), BlockType.FOOTNOTE, fnBounds, cur.line.fontSize, cur.line.fontName, cur.line.bold))
                i = k
                continue
            }

            if (LIST_MARKER.containsMatchIn(cur.text)) {
                flushParagraph()
                val textBuilder = StringBuilder(cur.text)
                var lastBottom = bounds.bottom
                var k = i + 1
                while (k < n) {
                    val nx = ordered[k]
                    if (nx.columnSide != cur.columnSide || eligible[k]) break
                    if (LIST_MARKER.containsMatchIn(nx.text) || isEdgeZone(nx.line.bounds)) break
                    val gap = nx.line.bounds.top - lastBottom
                    if (gap > cur.heightNorm * 0.95f) break
                    if (abs(nx.line.fontSize - cur.line.fontSize) > 0.8f) break
                    appendJoined(textBuilder, nx.text)
                    lastBottom = nx.line.bounds.bottom
                    k++
                }
                val itemBounds = (i until k).map { ordered[it].line.bounds }.reduce { a, c -> a.union(c) }
                blocks.add(AnalyzedBlock(pageIndex, blocks.size, textBuilder.toString(), BlockType.LIST_ITEM, itemBounds, cur.line.fontSize, cur.line.fontName, cur.line.bold))
                i = k
                continue
            }

            val rawSpacingText = TextNormalizer.sanitizeControlChars(cur.line.text).trim()
            val tableParts = TABLE_SPLIT.split(rawSpacingText).filter { it.isNotBlank() }
            if (tableParts.size >= 3) {
                flushParagraph()
                blocks.add(
                    AnalyzedBlock(
                        pageIndex, blocks.size, tableParts.joinToString("  |  "), BlockType.TABLE, bounds,
                        cur.line.fontSize, cur.line.fontName, cur.line.bold,
                    ),
                )
                i++
                continue
            }

            // Body line: paragraph assembly.
            val existing = paragraph
            if (existing == null) {
                paragraph = ParagraphBuilder(cur, rightEdgeBySide[cur.columnSide] ?: 1f)
            } else {
                val gap = bounds.top - existing.lastBottom
                val sameColumn = existing.columnSide == cur.columnSide
                val sizeClose = abs(cur.line.fontSize - existing.fontSize) <= maxOf(0.8f, existing.fontSize * 0.12f)
                val boldSame = cur.line.bold == existing.bold
                val gapBreak = gap > maxOf(existing.heightNorm * 0.95f, medianGap * 1.9f + 0.002f) || gap < -0.05f
                val indentBreak = sameColumn && bounds.left > existing.firstLeft + 0.025f && (existing.lastEndedSentence || existing.lastLineShort)
                val shortEndBreak = sameColumn && existing.lastEndedSentence && existing.lastLineShort && !existing.textEndsWithHyphen()
                if (!sameColumn || !sizeClose || !boldSame || gapBreak || indentBreak || shortEndBreak) {
                    flushParagraph()
                    paragraph = ParagraphBuilder(cur, rightEdgeBySide[cur.columnSide] ?: 1f)
                } else {
                    existing.append(cur)
                }
            }
            i++
        }
        flushParagraph()

        return PageAnalysis(pageIndex, blocks, headings, edgeCandidates, pageTitle)
    }

    private fun fontBasedLevel(fontSize: Float, profile: DocumentStyleProfile, bold: Boolean): Int {
        val idx = profile.headingSizes.indexOfFirst { abs(it - fontSize) <= 0.6f }
        return when {
            idx >= 0 -> 2 + idx
            bold -> 4
            else -> 3
        }
    }

    private fun isHeadingLine(text: String, line: ExtractedTextLine, profile: DocumentStyleProfile, isolated: Boolean): Boolean {
        if (text.length > 100) return false
        if (DOT_LEADER.containsMatchIn(text)) return false
        if (isPageNumber(text)) return false
        val pattern = HeadingPatterns.classify(text)
        val body = profile.bodyFontSize.coerceAtLeast(1f)
        val size = line.fontSize
        val ratio = size / body
        if (ratio <= 0.9f) return false
        val large = ratio >= 1.12f || size >= body + 1.0f
        val bold = line.bold
        val words = text.count { it == ' ' } + 1
        if (words > 14) return false
        val first = text.firstOrNull() ?: return false
        if (!(first.isUpperCase() || first.isDigit() || first in "“\"'([")) return false
        if (text.endsWith(",") || text.endsWith(";")) return false
        val allCaps = text.count { it.isLetter() } >= 3 && text.filter { it.isLetter() }.all { it.isUpperCase() }
        // Full-width or nearly full-width lines are not "centred" (and float rounding of
        // left=0.1/right=0.9 must not make them look narrow).
        val centered = abs(line.bounds.centerX - 0.5f) <= 0.075f && line.bounds.width < 0.72f
        val endsSentence = text.trimEnd('"', '”', '’', '\'', ')', ']').endsWith(".")
        val sentenceLike = endsSentence && !pattern.matched && !allCaps && !bold
        if (sentenceLike) return false

        val signalCount = listOf(large, bold, isolated, centered, allCaps).count { it }
        if (pattern.matched) {
            val layout = large || bold || centered || isolated || allCaps
            if (!layout) return false
            // Pure decimal numbering with only the isolation signal is weak evidence: a numbered
            // bibliography entry ("5. J. Foley, ... (1998).") looks exactly like that. Require a
            // non-citation shape unless a stronger typographic signal (size, weight, centring,
            // all-caps) is present.
            val strongLayout = large || bold || centered || allCaps
            if (!strongLayout && pattern.keyword == HeadingKeyword.NONE && pattern.number != null && isCitationLike(text)) {
                return false
            }
            return text.length <= 90 || (pattern.number != null && strongLayout)
        }
        return when {
            large -> signalCount >= 2
            bold && isolated && words <= 10 && text.length <= 70 -> true
            allCaps && isolated && (centered || bold) -> true
            else -> false
        }
    }

    private data class LineInfo(
        val line: ExtractedTextLine,
        val text: String,
        val heightNorm: Float,
        val columnSide: Int,
    )

    private class ParagraphBuilder(
        first: LineInfo,
        private val rightEdge: Float,
    ) {
        val columnSide: Int = first.columnSide
        val fontSize: Float = first.line.fontSize
        val bold: Boolean = first.line.bold
        val firstLeft: Float = first.line.bounds.left
        val heightNorm: Float = first.heightNorm
        val text: StringBuilder = StringBuilder(first.text)
        private var bounds: PageRect = first.line.bounds
        private var sizeSum: Float = first.line.fontSize
        private var count: Int = 1
        private val fontCounts = HashMap<String, Int>()
        private var firstFontName: String? = first.line.fontName
        var lastBottom: Float = first.line.bounds.bottom
            private set
        var lastLineShort: Boolean = first.line.bounds.right < rightEdge - 0.08f
            private set
        var lastEndedSentence: Boolean = endsSentence(first.text)
            private set
        private var lastLineRight: Float = first.line.bounds.right

        init {
            first.line.fontName?.let { fontCounts[it] = 1 }
        }

        fun textEndsWithHyphen(): Boolean = text.endsWith("-")

        fun append(cur: LineInfo) {
            if (text.endsWith("-") && text.length > 1 && text[text.length - 2].isLetter() && cur.text.firstOrNull()?.isLowerCase() == true) {
                text.setLength(text.length - 1)
                text.append(cur.text)
            } else {
                text.append(' ').append(cur.text)
            }
            bounds = bounds.union(cur.line.bounds)
            sizeSum += cur.line.fontSize
            count++
            cur.line.fontName?.let { fontCounts[it] = (fontCounts[it] ?: 0) + 1 }
            lastBottom = cur.line.bounds.bottom
            lastLineRight = cur.line.bounds.right
            lastLineShort = cur.line.bounds.right < rightEdge - 0.08f
            lastEndedSentence = endsSentence(cur.text)
        }

        fun build(pageIndex: Int, orderIndex: Int): AnalyzedBlock = AnalyzedBlock(
            pageIndex = pageIndex,
            orderIndex = orderIndex,
            text = TextNormalizer.collapseWhitespace(text.toString()),
            type = BlockType.PARAGRAPH,
            bounds = bounds,
            fontSize = sizeSum / count,
            fontName = fontCounts.maxByOrNull { it.value }?.key ?: firstFontName,
            bold = bold,
        )
    }

    companion object {
        private val DOT_LEADER = Regex("\\.{4,}|…{2,}|(?:\\s\\.){4,}|(?:_\\s*){4,}")
        private val LIST_MARKER = Regex("^([•●▪◦‣∙·\\-–—*]|\\(?\\d{1,3}[.)]|\\(?[a-zA-Z][.)]|\\(?[ivxlcdmIVXLCDM]+[.)])\\s+\\S")
        private val FOOTNOTE_START = Regex("^\\s*(\\d{1,2}|[*†‡§])\\s+\\S")
        private val TABLE_SPLIT = Regex("\\s{3,}")
        private val PAGE_NUMBER = Regex("^[\\s\\-–—]*([0-9]{1,4}|[ivxlcdmIVXLCDM]{1,8})[\\s\\-–—]*$")
        private val CITATION_LIKE = Regex(
            "(\\b[A-Z][a-z]?\\.\\s+[A-Z]\\b)|" +          // author initials: "J. Foley"
                "(\\((19|20)\\d{2}\\))|" +                  // year in parentheses: "(1998)"
                "(\\b(19|20)\\d{2}\\b)|" +                 // bare year
                "(\\bet al\\.?(?=\\s|$))|" +                 // "et al."
                "(\\bpp?\\.\\s*\\d+)|" +                  // "p. 12" / "pp. 12"
                "(\\b[A-Z][a-z]+,\\s+[A-Z]\\.)",            // "Foley, A." style list
        )

        /** Heuristic: does a numbered line read like a bibliographic reference rather than a title? */
        fun isCitationLike(text: String): Boolean = CITATION_LIKE.containsMatchIn(text)

        fun cleanText(text: String): String = TextNormalizer.collapseWhitespace(TextNormalizer.sanitizeControlChars(text))

        fun isPageNumber(text: String): Boolean = PAGE_NUMBER.matches(text.trim())

        fun normalizeEdgeText(text: String): String =
            TextNormalizer.normalizeForIndex(Regex("\\d+").replace(text, "#"))

        fun endsSentence(text: String): Boolean {
            val t = text.trimEnd('"', '”', '’', '\'', ')', ']', ' ')
            val last = t.lastOrNull() ?: return false
            return last == '.' || last == '!' || last == '?' || last == '…'
        }

        fun joinLines(parts: List<String>): String {
            val sb = StringBuilder()
            for (p in parts) appendJoined(sb, p)
            return sb.toString()
        }

        fun appendJoined(sb: StringBuilder, next: String) {
            if (sb.isNotEmpty() && sb.endsWith("-") && sb.length > 1 && sb[sb.length - 2].isLetter() && next.firstOrNull()?.isLowerCase() == true) {
                sb.setLength(sb.length - 1)
                sb.append(next)
            } else {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(next)
            }
        }

        private fun isEdgeZone(bounds: PageRect): Boolean = bounds.centerY <= 0.065f || bounds.centerY >= 0.935f
    }
}

/**
 * Accumulates lightweight per-page analysis across a document and finalises the section
 * hierarchy. Blocks are not retained: the caller persists them page by page and only the
 * heading candidates, edge-line candidates and title are kept in memory.
 */
class StructureAccumulator(
    private val outline: List<TocEntry> = emptyList(),
) {
    private data class LightPage(
        val pageIndex: Int,
        val headings: List<HeadingCandidate>,
        val edges: List<EdgeCandidate>,
    )

    private val pages = ArrayList<LightPage>()
    private val edgePages = HashMap<String, HashSet<Int>>()
    private var title: String? = null

    fun addPage(analysis: PageAnalysis) {
        pages.add(LightPage(analysis.pageIndex, analysis.headingCandidates, analysis.edgeCandidates))
        for (edge in analysis.edgeCandidates) {
            edgePages.getOrPut(edge.normalizedText) { HashSet() }.add(analysis.pageIndex)
        }
        if (title == null && !analysis.title.isNullOrBlank()) title = analysis.title
    }

    fun finalize(pageCount: Int): DocumentStructureResult {
        val totalPages = pageCount.coerceAtLeast(pages.size).coerceAtLeast(1)
        fun edgeConfirmed(edge: EdgeCandidate): Boolean {
            if (TextStructureAnalyzer.isPageNumber(edge.rawText)) return true
            val count = edgePages[edge.normalizedText]?.size ?: 0
            return count >= 3 || (count >= 2 && count >= ceil(totalPages * 0.5).toInt())
        }

        // Unconfirmed edge-zone lines are ordinary paragraphs (confirmed headers/footers stay).
        val retype = ArrayList<RetypeBlock>()
        val headerFooterBlocks = ArrayList<Pair<Int, Int>>()
        for (page in pages) {
            for (edge in page.edges) {
                if (edgeConfirmed(edge)) {
                    headerFooterBlocks.add(page.pageIndex to edge.orderIndex)
                } else {
                    retype.add(RetypeBlock(page.pageIndex, edge.orderIndex, BlockType.PARAGRAPH))
                }
            }
        }

        data class Working(
            val title: String,
            val level: Int,
            val startPage: Int,
            val seq: Float,
            val order: Int,
            val source: SectionSource,
        )

        val working = ArrayList<Working>()
        val chain = ArrayList<Float>() // page * 1000 + local seq, for stable ordering
        val candidates = pages.flatMap { page ->
            page.headings.map { h -> h to (h.pageIndex * 1000f + h.seq) }
        }.sortedBy { it.second }.toMutableList()

        // Merge PDF outline entries with heuristic heading candidates.
        for ((index, entry) in outline.withIndex()) {
            val normalizedEntry = TextNormalizer.normalizeForMatch(entry.title)
            if (normalizedEntry.isBlank()) continue
            var bestIdx = -1
            var bestScore = 0f
            for ((ci, pair) in candidates.withIndex()) {
                val (candidate, _) = pair
                if (abs(candidate.pageIndex - entry.pageIndex) > 1) continue
                val score = titleSimilarity(normalizedEntry, TextNormalizer.normalizeForMatch(candidate.text)) -
                    (if (candidate.pageIndex != entry.pageIndex) 0.15f else 0f)
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = ci
                }
            }
            if (bestIdx >= 0 && bestScore >= 0.6f) {
                val (candidate, _) = candidates.removeAt(bestIdx)
                working.add(
                    Working(
                        title = candidate.text,
                        level = entry.level.coerceIn(1, 6),
                        startPage = candidate.pageIndex,
                        seq = candidate.seq,
                        order = index,
                        source = SectionSource.OUTLINE,
                    ),
                )
            } else {
                val page = entry.pageIndex.coerceIn(0, totalPages - 1)
                working.add(
                    Working(
                        title = TextNormalizer.collapseWhitespace(entry.title),
                        level = entry.level.coerceIn(1, 6),
                        startPage = page,
                        seq = -0.5f,
                        order = index,
                        source = SectionSource.OUTLINE,
                    ),
                )
            }
        }
        for ((candidate, _) in candidates) {
            working.add(
                Working(
                    title = candidate.text,
                    level = candidate.level.coerceIn(1, 6),
                    startPage = candidate.pageIndex.coerceIn(0, totalPages - 1),
                    seq = candidate.seq,
                    order = 10_000,
                    source = SectionSource.HEURISTIC,
                ),
            )
        }
        if (working.isEmpty()) return DocumentStructureResult(emptyList(), retype, headerFooterBlocks, title)

        // Heuristic level normalisation: shift so the shallowest heading is level 1.
        val normalized = if (outline.isEmpty()) {
            val minLevel = working.minOf { it.level }
            working.map { it.copy(level = (it.level - (minLevel - 1)).coerceIn(1, 6)) }
        } else {
            working
        }

        val sorted = normalized.sortedWith(compareBy<Working> { it.startPage }.thenBy { it.seq }.thenBy { it.order })
        val parent = IntArray(sorted.size) { -1 }
        val stack = ArrayList<Int>()
        for (i in sorted.indices) {
            while (stack.isNotEmpty() && sorted[stack.last()].level >= sorted[i].level) stack.removeAt(stack.lastIndex)
            parent[i] = stack.lastOrNull() ?: -1
            stack.add(i)
        }
        val endPages = IntArray(sorted.size) { totalPages - 1 }
        for (i in sorted.indices) {
            for (j in i + 1 until sorted.size) {
                if (sorted[j].level <= sorted[i].level) {
                    endPages[i] = (sorted[j].startPage - 1).coerceAtLeast(sorted[i].startPage)
                    break
                }
            }
        }
        val sections = sorted.mapIndexed { i, w ->
            SectionDraft(
                title = w.title,
                level = w.level,
                startPage = w.startPage,
                endPage = endPages[i].coerceAtMost(totalPages - 1).coerceAtLeast(w.startPage),
                parentIndex = parent[i],
                orderIndex = i,
                source = w.source,
            )
        }
        return DocumentStructureResult(sections, retype, headerFooterBlocks, title)
    }

    private fun titleSimilarity(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1.0f
        if (a.length >= 8 && b.length >= 8 && (a.contains(b) || b.contains(a))) return 0.9f
        val ta = a.split(' ').filter { it.isNotEmpty() }.toSet()
        val tb = b.split(' ').filter { it.isNotEmpty() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        val inter = ta.intersect(tb).size.toFloat()
        val union = ta.union(tb).size.toFloat()
        val jaccard = inter / union
        val prefix = if (a.take(12) == b.take(12)) 0.35f else 0f
        return (jaccard * 0.85f + prefix).coerceAtMost(1f)
    }
}
