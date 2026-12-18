package com.pdfreader.core.common.model

enum class AnnotationType { HIGHLIGHT, NOTE }

enum class HighlightColor(val label: String) {
    YELLOW("Yellow"),
    GREEN("Green"),
    BLUE("Blue"),
    RED("Red"),
}

/**
 * A local annotation. Original PDF files are never modified. [rects] are normalised to the
 * page, so annotations remain in place across zoom levels and orientation changes.
 */
data class Annotation(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val type: AnnotationType,
    val color: HighlightColor? = null,
    val rects: List<PageRect> = emptyList(),
    val text: String? = null,
    val note: String? = null,
    val sectionId: String? = null,
    val blockId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

enum class BookmarkKind { PAGE, PASSAGE, TTS_PASSAGE }

data class Bookmark(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val sectionId: String? = null,
    val blockId: String? = null,
    val textOffset: Int? = null,
    val kind: BookmarkKind = BookmarkKind.PAGE,
    val label: String,
    val snippet: String? = null,
    val chunkOrdinal: Int? = null,
    val sentenceIndex: Int? = null,
    val createdAt: Long = 0L,
)
