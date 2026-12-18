package com.pdfreader.core.database

import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.RectCodec
import com.pdfreader.core.common.model.SearchEntry
import com.pdfreader.core.common.model.SearchHistoryEntry
import com.pdfreader.core.common.model.SectionSource
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsProgress
import com.pdfreader.core.common.model.TtsSettings
import com.pdfreader.core.common.model.VoiceGender

internal inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
    if (name == null) return default
    return enumValues<T>().firstOrNull { it.name == name } ?: default
}

internal fun FolderGrantEntity.toDomain() = FolderGrant(id, treeUri, displayName, addedAt, lastVerifiedAt, accessible)

internal fun DocumentEntity.toDomain() = Document(
    id = id,
    uri = uri,
    displayName = displayName,
    sizeBytes = sizeBytes,
    lastModified = lastModified,
    folderId = folderId,
    relativePath = relativePath,
    title = title,
    author = author,
    pageCount = pageCount,
    thumbnailPath = thumbnailPath,
    isFavorite = isFavorite,
    addedAt = addedAt,
    lastOpenedAt = lastOpenedAt,
    fingerprint = fingerprint,
    indexingState = enumOrDefault(indexingState, IndexingState.NONE),
    accessible = accessible,
    textLayerAvailable = textLayerAvailable,
    structureAt = structureAt,
    lastIndexedAt = lastIndexedAt,
    source = enumOrDefault(source, DocumentSource.SAF_TREE),
)

internal fun Document.toEntity() = DocumentEntity(
    id = id,
    uri = uri,
    displayName = displayName,
    sizeBytes = sizeBytes,
    lastModified = lastModified,
    folderId = folderId,
    relativePath = relativePath,
    title = title,
    author = author,
    pageCount = pageCount,
    thumbnailPath = thumbnailPath,
    isFavorite = isFavorite,
    addedAt = addedAt,
    lastOpenedAt = lastOpenedAt,
    fingerprint = fingerprint,
    indexingState = indexingState.name,
    accessible = accessible,
    textLayerAvailable = textLayerAvailable,
    structureAt = structureAt,
    lastIndexedAt = lastIndexedAt,
    source = source.name,
)

internal fun PageEntity.toDomain() = PageRecord(
    documentId = documentId,
    pageIndex = pageIndex,
    widthPoints = widthPoints,
    heightPoints = heightPoints,
    rotation = rotation,
    hasTextLayer = hasTextLayer,
    charCount = charCount,
    textExtractedAt = textExtractedAt,
    ocrState = enumOrDefault(ocrState, OcrState.NOT_NEEDED),
    ocrConfidence = ocrConfidence,
    ocrAt = ocrAt,
)

internal fun PageRecord.toEntity() = PageEntity(
    documentId = documentId,
    pageIndex = pageIndex,
    widthPoints = widthPoints,
    heightPoints = heightPoints,
    rotation = rotation,
    hasTextLayer = hasTextLayer,
    charCount = charCount,
    textExtractedAt = textExtractedAt,
    ocrState = ocrState.name,
    ocrConfidence = ocrConfidence,
    ocrAt = ocrAt,
)

internal fun TextBlockEntity.toDomain() = TextBlock(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    orderIndex = orderIndex,
    text = text,
    type = enumOrDefault(type, BlockType.UNKNOWN),
    bounds = PageRect(leftNorm, topNorm, rightNorm, bottomNorm),
    sectionId = sectionId,
    fontSize = fontSize,
    fontName = fontName,
    isOcr = isOcr,
    language = language,
)

internal fun TextBlock.toEntity() = TextBlockEntity(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    orderIndex = orderIndex,
    text = text,
    type = type.name,
    leftNorm = bounds.left,
    topNorm = bounds.top,
    rightNorm = bounds.right,
    bottomNorm = bounds.bottom,
    sectionId = sectionId,
    fontSize = fontSize,
    fontName = fontName,
    isOcr = isOcr,
    language = language,
)

internal fun DocumentSectionEntity.toDomain() = DocumentSection(
    id = id,
    documentId = documentId,
    title = title,
    level = level,
    startPage = startPage,
    endPage = endPage,
    parentId = parentId,
    orderIndex = orderIndex,
    source = enumOrDefault(source, SectionSource.HEURISTIC),
)

internal fun DocumentSection.toEntity() = DocumentSectionEntity(
    id = id,
    documentId = documentId,
    title = title,
    level = level,
    startPage = startPage,
    endPage = endPage,
    parentId = parentId,
    orderIndex = orderIndex,
    source = source.name,
)

internal fun SearchEntry.toEntity() = SearchEntryEntity(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    sectionId = sectionId,
    blockId = blockId,
    originalText = originalText,
    searchableText = searchableText,
    orderIndex = orderIndex,
)

internal fun SearchEntryEntity.toDomain() = SearchEntry(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    sectionId = sectionId,
    blockId = blockId,
    originalText = originalText,
    searchableText = searchableText,
    orderIndex = orderIndex,
)

internal fun ReadingProgressEntity.toDomain() = ReadingProgress(documentId, pageIndex, pageProgress, blockId, updatedAt)

internal fun ReadingProgress.toEntity() = ReadingProgressEntity(documentId, pageIndex, pageProgress, blockId, updatedAt)

internal fun BookmarkEntity.toDomain() = Bookmark(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    sectionId = sectionId,
    blockId = blockId,
    textOffset = textOffset,
    kind = enumOrDefault(kind, BookmarkKind.PAGE),
    label = label,
    snippet = snippet,
    chunkOrdinal = chunkOrdinal,
    sentenceIndex = sentenceIndex,
    createdAt = createdAt,
)

internal fun Bookmark.toEntity() = BookmarkEntity(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    sectionId = sectionId,
    blockId = blockId,
    textOffset = textOffset,
    kind = kind.name,
    label = label,
    snippet = snippet,
    chunkOrdinal = chunkOrdinal,
    sentenceIndex = sentenceIndex,
    createdAt = createdAt,
)

internal fun AnnotationEntity.toDomain() = Annotation(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    type = enumOrDefault(type, AnnotationType.NOTE),
    color = color?.let { enumOrDefault(it, HighlightColor.YELLOW) },
    rects = RectCodec.decode(rects),
    text = text,
    note = note,
    sectionId = sectionId,
    blockId = blockId,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun Annotation.toEntity() = AnnotationEntity(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    type = type.name,
    color = color?.name,
    rects = RectCodec.encode(rects),
    text = text,
    note = note,
    sectionId = sectionId,
    blockId = blockId,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun TtsProgressEntity.toDomain() = TtsProgress(
    documentId = documentId,
    chunkOrdinal = chunkOrdinal,
    blockId = blockId,
    pageIndex = pageIndex,
    textOffset = textOffset,
    sentenceIndex = sentenceIndex,
    snippet = snippet,
    updatedAt = updatedAt,
)

internal fun TtsProgress.toEntity() = TtsProgressEntity(
    documentId = documentId,
    chunkOrdinal = chunkOrdinal,
    blockId = blockId,
    pageIndex = pageIndex,
    textOffset = textOffset,
    sentenceIndex = sentenceIndex,
    snippet = snippet,
    updatedAt = updatedAt,
)

internal fun TtsSettingsEntity.toDomain() = TtsSettings(
    languageTag = languageTag,
    voiceName = voiceName,
    gender = enumOrDefault(gender, VoiceGender.UNKNOWN),
    updatedAt = updatedAt,
)

internal fun TtsSettings.toEntity() = TtsSettingsEntity(
    languageTag = languageTag,
    voiceName = voiceName,
    gender = gender.name,
    updatedAt = updatedAt,
)

internal fun SearchHistoryEntity.toDomain() = SearchHistoryEntry(query, lastUsedAt, useCount)
