package com.pdfreader.core.pdfengine.engine

import android.content.Context
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.ExtractedTextLine
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PdfMetadata
import com.pdfreader.core.common.model.TocEntry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text, outline and metadata extraction backed by PDFBox-Android. Used by both rendering
 * engines, since neither PDFiumAndroid 1.9.2 nor android.graphics.pdf.PdfRenderer exposes
 * text. All access to a PDFBox document is serialised per document and additionally bounded
 * to a single worker thread.
 */
@Singleton
class PdfBoxTextExtractor @Inject constructor(
    @ApplicationContext context: Context,
    private val fileProvider: PdfFileProvider,
) {
    private class BoxDoc(val document: PDDocument, val mutex: Mutex)

    private val docs = ConcurrentHashMap<String, BoxDoc>()
    private val openLock = Mutex()
    private val textDispatcher = Dispatchers.IO.limitedParallelism(1)

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    suspend fun extract(handle: PdfHandle, pageIndex: Int): ExtractedPageText = withContext(textDispatcher) {
        val boxDoc = openDoc(handle)
        boxDoc.mutex.withLock {
            val doc = boxDoc.document
            if (pageIndex !in 0 until doc.numberOfPages) {
                throw PdfTextExtractionException("Page $pageIndex is outside the document (${doc.numberOfPages} pages)")
            }
            try {
                val page = doc.getPage(pageIndex)
                val rotation = ((page.rotation % 360) + 360) % 360
                val box = page.cropBox ?: page.mediaBox
                val boxW = box.width
                val boxH = box.height
                val swapped = rotation == 90 || rotation == 270
                val displayW = if (swapped) boxH else boxW
                val displayH = if (swapped) boxW else boxH
                if (displayW <= 0f || displayH <= 0f) {
                    return@withLock ExtractedPageText(pageIndex, 0f, 0f, rotation, emptyList())
                }
                val stripper = LineCollectingStripper(displayW, displayH)
                stripper.setSortByPosition(true)
                stripper.setStartPage(pageIndex + 1)
                stripper.setEndPage(pageIndex + 1)
                stripper.getText(doc)
                ExtractedPageText(
                    pageIndex = pageIndex,
                    widthPoints = displayW,
                    heightPoints = displayH,
                    rotation = rotation,
                    lines = stripper.lines.toList(),
                )
            } catch (e: PdfEngineException) {
                throw e
            } catch (e: Throwable) {
                throw PdfTextExtractionException("Text extraction failed on page ${pageIndex + 1}: ${e.message}", e)
            }
        }
    }

    suspend fun outline(handle: PdfHandle): List<TocEntry> = withContext(textDispatcher) {
        val boxDoc = openDoc(handle)
        boxDoc.mutex.withLock {
            val doc = boxDoc.document
            val root = try {
                doc.documentCatalog?.documentOutline
            } catch (e: Throwable) {
                null
            } ?: return@withLock emptyList()
            val out = ArrayList<TocEntry>()
            fun walk(node: PDOutlineNode, level: Int) {
                if (out.size >= MAX_OUTLINE_ENTRIES) return
                var item: PDOutlineItem? = node.firstChild
                while (item != null && out.size < MAX_OUTLINE_ENTRIES) {
                    val title = item.title?.replace(WHITESPACE, " ")?.trim().orEmpty()
                    val pageIndex = resolvePageIndex(doc, item)
                    if (title.isNotEmpty() && pageIndex != null && pageIndex in 0 until doc.numberOfPages) {
                        out.add(TocEntry(title = title, level = level.coerceAtMost(6), pageIndex = pageIndex))
                    }
                    if (item.firstChild != null) walk(item, level + 1)
                    item = item.nextSibling
                }
            }
            try {
                walk(root, 1)
            } catch (e: Throwable) {
                // A malformed outline must not break text extraction; return what was parsed.
            }
            out
        }
    }

    suspend fun metadata(handle: PdfHandle): PdfMetadata? = withContext(textDispatcher) {
        try {
            val boxDoc = openDoc(handle)
            boxDoc.mutex.withLock {
                val info = boxDoc.document.documentInformation ?: return@withLock null
                PdfMetadata(
                    title = info.title?.trim()?.takeIf { it.isNotEmpty() },
                    author = info.author?.trim()?.takeIf { it.isNotEmpty() },
                    subject = info.subject?.trim()?.takeIf { it.isNotEmpty() },
                    producer = info.producer?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        } catch (e: Throwable) {
            null
        }
    }

    suspend fun close(documentId: String) {
        val boxDoc = docs.remove(documentId) ?: return
        withContext(textDispatcher) {
            boxDoc.mutex.withLock {
                runCatching { boxDoc.document.close() }
            }
        }
    }

    suspend fun closeAll() {
        val ids = docs.keys.toList()
        ids.forEach { close(it) }
    }

    private fun resolvePageIndex(doc: PDDocument, item: PDOutlineItem): Int? {
        return try {
            val page = item.findDestinationPage(doc)
            if (page != null) {
                val idx = doc.pages.indexOf(page)
                if (idx >= 0) return idx
            }
            val dest = item.destination
            if (dest is PDPageDestination) {
                val n = dest.retrievePageNumber()
                if (n >= 0) return n
            }
            null
        } catch (e: Throwable) {
            null
        }
    }

    private suspend fun openDoc(handle: PdfHandle): BoxDoc {
        docs[handle.documentId]?.let { return it }
        return openLock.withLock {
            docs[handle.documentId]?.let { return@withLock it }
            withContext(textDispatcher) {
                val file = fileProvider.localFile(handle.uri, handle.documentId)
                    ?: throw PdfTextExtractionException("Document bytes are not accessible for text extraction")
                val document = try {
                    PDDocument.load(file, MemoryUsageSetting.setupMixed(8L * 1024 * 1024))
                } catch (e: Throwable) {
                    if (e.javaClass.simpleName.contains("Password", ignoreCase = true)) {
                        throw PdfPasswordProtectedException(cause = e)
                    }
                    throw PdfTextExtractionException("Unable to parse PDF text layer: ${e.message}", e)
                }
                BoxDoc(document, Mutex()).also { docs[handle.documentId] = it }
            }
        }
    }

    /**
     * Collects one [ExtractedTextLine] per visual line with font and normalised bounds.
     *
     * PDFTextStripper is configured with very large spacing tolerances so that it only splits a
     * line into chunks at huge horizontal gaps (table columns). Word boundaries are then
     * reconstructed from glyph geometry: normally spaced text uses roughly half a space width as
     * the threshold, while letter-spaced headings (where every glyph has uniform extra tracking)
     * use tracking + half a space width, so "P r e v i o u s   W o r k" becomes "Previous Work"
     * while normal words stay separated.
     */
    private class LineCollectingStripper(
        private val displayWidth: Float,
        private val displayHeight: Float,
    ) : PDFTextStripper() {
        private data class Chunk(val positions: List<TextPosition>, val separatorBefore: Boolean)
        private data class Glyph(val position: TextPosition, val text: String)

        val lines = ArrayList<ExtractedTextLine>()
        private val chunks = ArrayList<Chunk>()
        private var pendingSeparator = false

        init {
            setSpacingTolerance(10f)
            setAverageCharTolerance(10f)
        }

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            if (textPositions.isNullOrEmpty()) return
            chunks.add(Chunk(ArrayList(textPositions), pendingSeparator))
            pendingSeparator = false
        }

        override fun writeWordSeparator() {
            if (chunks.isNotEmpty()) pendingSeparator = true
        }

        override fun writeLineSeparator() {
            flush()
        }

        override fun writePageEnd() {
            flush()
            super.writePageEnd()
        }

        private fun flush() {
            pendingSeparator = false
            if (chunks.isEmpty()) return
            val positions = ArrayList<TextPosition>()
            for (chunk in chunks) positions.addAll(chunk.positions)
            val rawLine = buildLineText(chunks)
            chunks.clear()
            val text = WHITESPACE.replace(rawLine, " ").trim()
            if (text.isEmpty() || positions.isEmpty()) return
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            var sizeSum = 0f
            var sizeCount = 0
            val fontCounts = HashMap<String, Int>()
            for (p in positions) {
                val unicode = try {
                    p.unicode
                } catch (e: Throwable) {
                    null
                }
                if (unicode.isNullOrBlank()) continue
                val size = fontSize(p)
                val x = p.x
                val baseline = p.y
                val dir = (((p.dir.toInt() % 360) + 360) % 360)
                val advance = if (dir == 90 || dir == 270) {
                    maxOf(p.heightDir, size * 0.5f)
                } else {
                    maxOf(p.widthDirAdj, size * 0.25f)
                }
                val x2 = if (dir == 180) x - advance else x + advance
                val glyphLeft = minOf(x, x2)
                val glyphRight = maxOf(x, x2)
                val glyphTop = baseline - 0.80f * size
                val glyphBottom = baseline + 0.25f * size
                if (glyphLeft < left) left = glyphLeft
                if (glyphRight > right) right = glyphRight
                if (glyphTop < top) top = glyphTop
                if (glyphBottom > bottom) bottom = glyphBottom
                sizeSum += size
                sizeCount++
                val fontName = try {
                    p.font?.name?.let(::cleanFontName) ?: "unknown"
                } catch (e: Throwable) {
                    "unknown"
                }
                fontCounts[fontName] = (fontCounts[fontName] ?: 0) + 1
            }
            if (sizeCount == 0) return
            val bounds = PageRect.fromPixels(left, top, right, bottom, displayWidth, displayHeight)
            if (bounds.isEmpty()) return
            val dominant = fontCounts.maxByOrNull { it.value }?.key
            val lower = dominant?.lowercase().orEmpty()
            lines.add(
                ExtractedTextLine(
                    text = if (rawLine.contains("   ")) rawLine.trim() else text,
                    bounds = bounds,
                    fontSize = sizeSum / sizeCount,
                    fontName = dominant,
                    bold = BOLD_PATTERN.containsMatchIn(lower),
                    italic = ITALIC_PATTERN.containsMatchIn(lower),
                ),
            )
        }

        private fun buildLineText(lineChunks: List<Chunk>): String {
            val out = StringBuilder()
            for ((index, chunk) in lineChunks.withIndex()) {
                if (index > 0 && chunk.separatorBefore) appendSeparator(out)
                val glyphs = ArrayList<Glyph>(chunk.positions.size)
                for (p in chunk.positions) {
                    val unicode = try {
                        p.unicode
                    } catch (e: Throwable) {
                        null
                    } ?: continue
                    if (unicode.isEmpty()) continue
                    glyphs.add(Glyph(p, unicode))
                }
                if (glyphs.isEmpty()) continue

                val gaps = ArrayList<Float>()
                var previousNonSpace: TextPosition? = null
                for (glyph in glyphs) {
                    if (glyph.text.isBlank()) {
                        previousNonSpace = null
                        continue
                    }
                    val prev = previousNonSpace
                    if (prev != null) gaps.add(glyph.position.x - glyphEnd(prev))
                    previousNonSpace = glyph.position
                }
                val sizes = glyphs.map { fontSize(it.position) }.sorted()
                val em = sizes[sizes.size / 2].coerceAtLeast(1f)
                val spaceWidths = glyphs.mapNotNull { p ->
                    val w = p.position.widthOfSpace
                    if (w.isFinite() && w > 0f) w else null
                }.sorted()
                val spaceWidth = (if (spaceWidths.isNotEmpty()) spaceWidths[spaceWidths.size / 2] else em * 0.28f)
                    .coerceIn(em * 0.12f, em * 0.6f)
                val threshold = gapThreshold(gaps, em, spaceWidth)

                var prevEnd: Float? = null
                var lastWasSpace = out.isEmpty() || out.last() == ' '
                for (glyph in glyphs) {
                    val p = glyph.position
                    val unicode = glyph.text
                    if (unicode.isBlank()) {
                        if (!lastWasSpace) {
                            out.append(' ')
                            lastWasSpace = true
                        }
                        prevEnd = maxOf(glyphEnd(p), p.x + spaceWidth)
                        continue
                    }
                    val end = prevEnd
                    if (end != null) {
                        val gap = p.x - end
                        if (gap > threshold && !lastWasSpace) {
                            out.append(' ')
                            lastWasSpace = true
                        }
                    }
                    out.append(unicode)
                    lastWasSpace = false
                    prevEnd = glyphEnd(p)
                }
            }
            return out.toString().trim()
        }

        private fun appendSeparator(out: StringBuilder) {
            if (out.isEmpty()) return
            while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
            // Wide gap (e.g. table columns): keep the triple-space column marker.
            out.append("   ")
        }

        /**
         * Picks the inter-glyph gap (points) above which a space is inserted. Letter-spaced lines
         * have uniformly positive gaps (the tracking); their word gaps are tracking + space width.
         * Normally spaced lines have near-zero intra-word gaps, so half a space width separates
         * words. Explicit space glyphs are handled separately and never duplicated.
         */
        private fun gapThreshold(gaps: List<Float>, em: Float, spaceWidth: Float): Float {
            val positive = gaps.filter { it > 0f }.sorted()
            if (positive.size >= 4) {
                val q1 = positive[positive.size / 4]
                val median = positive[positive.size / 2]
                if (q1 > em * 0.05f && median < q1 * 1.8f + em * 0.02f) {
                    val intra = positive.filter { it <= median * 1.25f + em * 0.01f }
                    val tracking = if (intra.isNotEmpty()) intra[intra.size / 2] else q1
                    return tracking + spaceWidth * 0.55f
                }
            }
            return spaceWidth * 0.55f
        }

        private fun fontSize(p: TextPosition): Float {
            val pt = p.fontSizeInPt
            if (pt > 0) return pt.toFloat()
            val h = p.heightDir
            return if (h > 0f) h else 10f
        }

        private fun glyphEnd(p: TextPosition): Float {
            val width = p.widthDirAdj
            return p.x + if (width > 0f) width else fontSize(p) * 0.5f
        }
    }

    companion object {
        private const val MAX_OUTLINE_ENTRIES = 2000
        private val WHITESPACE = Regex("\\s+")
        private val SUBSET_PREFIX = Regex("^[A-Z]{6}\\+")
        private val BOLD_PATTERN = Regex("bold|black|heavy|demi|semibold|extrabold|ultrabold")
        private val ITALIC_PATTERN = Regex("italic|oblique")
        private fun cleanFontName(raw: String): String = SUBSET_PREFIX.replace(raw, "")
    }
}
