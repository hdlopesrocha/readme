package com.pdfreader.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "folder_grants",
    indices = [Index(value = ["treeUri"], unique = true)],
)
data class FolderGrantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val treeUri: String,
    val displayName: String,
    val addedAt: Long,
    val lastVerifiedAt: Long?,
    val accessible: Boolean,
)

@Entity(
    tableName = "documents",
    indices = [Index(value = ["uri"], unique = true), Index("folderId"), Index("lastOpenedAt")],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val folderId: Long?,
    val relativePath: String,
    val title: String?,
    val author: String?,
    val pageCount: Int?,
    val thumbnailPath: String?,
    val isFavorite: Boolean,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val fingerprint: String?,
    val indexingState: String,
    val accessible: Boolean,
    val textLayerAvailable: Boolean?,
    val structureAt: Long?,
    val lastIndexedAt: Long?,
    val source: String,
)

@Entity(tableName = "tts_settings")
data class TtsSettingsEntity(
    @PrimaryKey val languageTag: String,
    val voiceName: String?,
    val gender: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "pages",
    primaryKeys = ["documentId", "pageIndex"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class PageEntity(
    val documentId: String,
    val pageIndex: Int,
    val widthPoints: Float,
    val heightPoints: Float,
    val rotation: Int,
    val hasTextLayer: Boolean,
    val charCount: Int,
    val textExtractedAt: Long?,
    val ocrState: String,
    val ocrConfidence: Float?,
    val ocrAt: Long?,
)

@Entity(
    tableName = "text_blocks",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId", "pageIndex", "orderIndex"), Index("documentId", "sectionId")],
)
data class TextBlockEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val orderIndex: Int,
    val text: String,
    val type: String,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val sectionId: String?,
    val fontSize: Float?,
    val fontName: String?,
    val isOcr: Boolean,
    val language: String?,
)

@Entity(
    tableName = "document_sections",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class DocumentSectionEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val title: String,
    val level: Int,
    val startPage: Int,
    val endPage: Int,
    val parentId: String?,
    val orderIndex: Int,
    val source: String,
)

@Entity(
    tableName = "search_entries",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class SearchEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: String,
    val pageIndex: Int,
    val sectionId: String?,
    val blockId: String,
    val originalText: String,
    val searchableText: String,
    val orderIndex: Int,
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReadingProgressEntity(
    @PrimaryKey val documentId: String,
    val pageIndex: Int,
    val pageProgress: Float,
    val blockId: String?,
    val updatedAt: Long,
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val sectionId: String?,
    val blockId: String?,
    val textOffset: Int?,
    val kind: String,
    val label: String,
    val snippet: String?,
    val chunkOrdinal: Int?,
    val sentenceIndex: Int?,
    val createdAt: Long,
)

@Entity(
    tableName = "annotations",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId", "pageIndex")],
)
data class AnnotationEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val type: String,
    val color: String?,
    val rects: String,
    val text: String?,
    val note: String?,
    val sectionId: String?,
    val blockId: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "tts_progress",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TtsProgressEntity(
    @PrimaryKey val documentId: String,
    val chunkOrdinal: Int,
    val blockId: String?,
    val pageIndex: Int,
    val textOffset: Int,
    val sentenceIndex: Int,
    val snippet: String?,
    val updatedAt: Long,
)

@Entity(
    tableName = "search_history",
    indices = [Index(value = ["query"], unique = true)],
)
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val query: String,
    val lastUsedAt: Long,
    val useCount: Int,
)
