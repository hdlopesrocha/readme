package com.pdfreader.core.common.model

enum class BlockType { TITLE, HEADING, PARAGRAPH, LIST_ITEM, TABLE, FOOTNOTE, HEADER, FOOTER, UNKNOWN }

enum class SectionSource { OUTLINE, HEURISTIC }

enum class OcrState { NOT_NEEDED, REQUIRED, DONE, FAILED }

data class PdfPageInfo(
    val index: Int,
    val widthPoints: Float,
    val heightPoints: Float,
    val rotation: Int = 0,
) {
    /** Height / width ratio of the displayed page. */
    val aspectRatio: Float get() = if (widthPoints > 0f) heightPoints / widthPoints else 1.414f
}

data class PdfMetadata(
    val title: String? = null,
    val author: String? = null,
    val subject: String? = null,
    val producer: String? = null,
)

data class TocEntry(val title: String, val level: Int, val pageIndex: Int)

/** One physical line of text extracted from a PDF page, in normalised displayed-page coordinates. */
data class ExtractedTextLine(
    val text: String,
    val bounds: PageRect,
    val fontSize: Float,
    val fontName: String? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
)

const val MIN_TEXT_LAYER_ALNUM_CHARS = 25

data class ExtractedPageText(
    val pageIndex: Int,
    val widthPoints: Float,
    val heightPoints: Float,
    val rotation: Int = 0,
    val lines: List<ExtractedTextLine> = emptyList(),
) {
    val alnumCount: Int get() = lines.sumOf { line -> line.text.count { it.isLetterOrDigit() } }
    val hasUsableText: Boolean get() = alnumCount >= MIN_TEXT_LAYER_ALNUM_CHARS
    val fullText: String get() = lines.joinToString("\n") { it.text }
}

data class TextBlock(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val orderIndex: Int,
    val text: String,
    val type: BlockType,
    val bounds: PageRect,
    val sectionId: String? = null,
    val fontSize: Float? = null,
    val fontName: String? = null,
    val isOcr: Boolean = false,
    val language: String? = null,
)

data class DocumentSection(
    val id: String,
    val documentId: String,
    val title: String,
    val level: Int,
    val startPage: Int,
    val endPage: Int,
    val parentId: String? = null,
    val orderIndex: Int = 0,
    val source: SectionSource = SectionSource.HEURISTIC,
)

/** Persisted per-page metadata. */
data class PageRecord(
    val documentId: String,
    val pageIndex: Int,
    val widthPoints: Float = 0f,
    val heightPoints: Float = 0f,
    val rotation: Int = 0,
    val hasTextLayer: Boolean = false,
    val charCount: Int = 0,
    val textExtractedAt: Long? = null,
    val ocrState: OcrState = OcrState.NOT_NEEDED,
    val ocrConfidence: Float? = null,
    val ocrAt: Long? = null,
)

data class OcrPageResult(
    val pageIndex: Int,
    val blocks: List<TextBlock>,
    val lines: List<ExtractedTextLine> = emptyList(),
    val averageConfidence: Float? = null,
    val succeeded: Boolean = true,
    val errorMessage: String? = null,
)

data class StructureResult(
    val documentId: String,
    val pageCount: Int,
    val sections: List<DocumentSection>,
)
