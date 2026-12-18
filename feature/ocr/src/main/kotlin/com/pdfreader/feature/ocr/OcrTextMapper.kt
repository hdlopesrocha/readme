package com.pdfreader.feature.ocr

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.text.TextNormalizer

data class OcrLineInput(
    val text: String,
    val bounds: PageRect,
    val confidence: Float? = null,
)

data class OcrParagraphInput(
    val lines: List<OcrLineInput>,
    val bounds: PageRect,
)

/**
 * Pure mapping from recognition output to text blocks. Bounding boxes are normalised to the
 * rendered page image, which covers the whole page, so OCR blocks share the coordinate
 * space of native text blocks.
 */
object OcrTextMapper {

    fun toBlocks(documentId: String, pageIndex: Int, paragraphs: List<OcrParagraphInput>): List<TextBlock> {
        val out = ArrayList<TextBlock>()
        for (paragraph in paragraphs) {
            val text = TextNormalizer.collapseWhitespace(paragraph.lines.joinToString(" ") { it.text })
            if (text.none { it.isLetterOrDigit() }) continue
            val bounds = (paragraph.lines.map { it.bounds }.reduceOrNull { a, b -> a.union(b) } ?: paragraph.bounds).clamp01()
            if (bounds.isEmpty()) continue
            val order = out.size
            out.add(
                TextBlock(
                    id = "$documentId:p$pageIndex:b$order",
                    documentId = documentId,
                    pageIndex = pageIndex,
                    orderIndex = order,
                    text = text,
                    type = BlockType.PARAGRAPH,
                    bounds = bounds,
                    isOcr = true,
                ),
            )
        }
        return out
    }

    /** Average confidence over lines that reported one, normalised to [0, 1]. */
    fun averageConfidence(paragraphs: List<OcrParagraphInput>): Float? {
        val values = paragraphs.flatMap { it.lines }.mapNotNull { it.confidence }
            .map { if (it > 1f) it / 100f else it }
            .filter { it.isFinite() }
            .map { it.coerceIn(0f, 1f) }
        return if (values.isEmpty()) null else values.average().toFloat()
    }

    fun linesOf(paragraphs: List<OcrParagraphInput>): List<com.pdfreader.core.common.model.ExtractedTextLine> =
        paragraphs.flatMap { p ->
            p.lines.map { l ->
                com.pdfreader.core.common.model.ExtractedTextLine(
                    text = l.text,
                    bounds = l.bounds.clamp01(),
                    fontSize = 0f,
                    fontName = null,
                    bold = false,
                    italic = false,
                )
            }
        }

    fun normalizeConfidence(value: Float?): Float? {
        if (value == null || !value.isFinite()) return null
        return (if (value > 1f) value / 100f else value).coerceIn(0f, 1f)
    }
}
