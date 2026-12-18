package com.pdfreader.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderGrantDao {
    @Query("SELECT * FROM folder_grants ORDER BY addedAt ASC")
    fun observeAll(): Flow<List<FolderGrantEntity>>

    @Query("SELECT * FROM folder_grants ORDER BY addedAt ASC")
    suspend fun getAll(): List<FolderGrantEntity>

    @Query("SELECT * FROM folder_grants WHERE id = :id")
    suspend fun getById(id: Long): FolderGrantEntity?

    @Query("SELECT * FROM folder_grants WHERE treeUri = :treeUri")
    suspend fun getByUri(treeUri: String): FolderGrantEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: FolderGrantEntity): Long

    @Query("DELETE FROM folder_grants WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE folder_grants SET accessible = :accessible, lastVerifiedAt = :at WHERE id = :id")
    suspend fun updateVerified(id: Long, accessible: Boolean, at: Long)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY displayName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE folderId = :folderId ORDER BY relativePath COLLATE NOCASE ASC")
    fun observeInFolder(folderId: Long): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE lastOpenedAt IS NOT NULL ORDER BY lastOpenedAt DESC LIMIT :limit")
    fun observeRecents(limit: Int): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE isFavorite = 1 ORDER BY displayName COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observeById(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getById(id: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE folderId = :folderId")
    suspend fun getByFolder(folderId: Long): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE uri = :uri")
    suspend fun getByUri(uri: String): DocumentEntity?

    @Upsert
    suspend fun upsertAll(documents: List<DocumentEntity>)

    @Upsert
    suspend fun upsert(document: DocumentEntity)

    @Query("DELETE FROM documents WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM documents WHERE folderId = :folderId")
    suspend fun deleteByFolder(folderId: Long)

    @Query("UPDATE documents SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE documents SET lastOpenedAt = :at WHERE id = :id")
    suspend fun markOpened(id: String, at: Long)

    @Query("UPDATE documents SET thumbnailPath = :path WHERE id = :id")
    suspend fun updateThumbnail(id: String, path: String?)

    @Query("UPDATE documents SET pageCount = :pageCount, title = :title, author = :author WHERE id = :id")
    suspend fun updatePdfInfo(id: String, pageCount: Int, title: String?, author: String?)

    @Query("UPDATE documents SET indexingState = :state WHERE id = :id")
    suspend fun updateIndexingState(id: String, state: String)

    @Query("UPDATE documents SET accessible = :accessible WHERE id = :id")
    suspend fun updateAccessibility(id: String, accessible: Boolean)

    @Query("UPDATE documents SET structureAt = :structureAt, lastIndexedAt = :lastIndexedAt WHERE id = :id")
    suspend fun updateStructureState(id: String, structureAt: Long?, lastIndexedAt: Long?)

    @Query("UPDATE documents SET indexingState = 'NONE', structureAt = NULL, lastIndexedAt = NULL, textLayerAvailable = NULL WHERE id = :id")
    suspend fun resetDerivedState(id: String)

    @Query("UPDATE documents SET textLayerAvailable = :available WHERE id = :id")
    suspend fun updateTextLayer(id: String, available: Boolean?)

    @Query("UPDATE documents SET sizeBytes = :sizeBytes, lastModified = :lastModified, fingerprint = :fingerprint WHERE id = :id")
    suspend fun updateVersion(id: String, sizeBytes: Long, lastModified: Long, fingerprint: String?)

    @Query("SELECT * FROM documents WHERE instr(lower(displayName), lower(:query)) > 0 ORDER BY displayName COLLATE NOCASE ASC LIMIT :limit")
    suspend fun searchByFilename(query: String, limit: Int): List<DocumentEntity>
}

@Dao
interface PageDao {
    @Query("SELECT * FROM pages WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun get(documentId: String, pageIndex: Int): PageEntity?

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY pageIndex ASC")
    suspend fun getForDocument(documentId: String): List<PageEntity>

    @Upsert
    suspend fun upsert(page: PageEntity)

    @Query("UPDATE pages SET ocrState = :state, ocrConfidence = :confidence, ocrAt = :at WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun updateOcrState(documentId: String, pageIndex: Int, state: String, confidence: Float?, at: Long?)

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)
}

@Dao
interface TextBlockDao {
    @Query("SELECT * FROM text_blocks WHERE documentId = :documentId AND pageIndex = :pageIndex ORDER BY orderIndex ASC")
    suspend fun getForPage(documentId: String, pageIndex: Int): List<TextBlockEntity>

    @Query("SELECT * FROM text_blocks WHERE documentId = :documentId ORDER BY pageIndex ASC, orderIndex ASC")
    suspend fun getForDocument(documentId: String): List<TextBlockEntity>

    @Query("SELECT * FROM text_blocks WHERE documentId = :documentId AND sectionId = :sectionId ORDER BY pageIndex ASC, orderIndex ASC LIMIT :limit")
    suspend fun getForSection(documentId: String, sectionId: String, limit: Int): List<TextBlockEntity>

    @Upsert
    suspend fun upsertAll(blocks: List<TextBlockEntity>)

    @Query("DELETE FROM text_blocks WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun deleteForPage(documentId: String, pageIndex: Int)

    @Query("DELETE FROM text_blocks WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)

    @Query("UPDATE text_blocks SET type = :type WHERE documentId = :documentId AND id = :blockId")
    suspend fun updateType(documentId: String, blockId: String, type: String)

    @Query("UPDATE text_blocks SET sectionId = NULL WHERE documentId = :documentId")
    suspend fun clearSections(documentId: String)

    @Query("UPDATE text_blocks SET sectionId = :sectionId WHERE documentId = :documentId AND pageIndex BETWEEN :startPage AND :endPage")
    suspend fun assignSectionRange(documentId: String, sectionId: String, startPage: Int, endPage: Int)
}

@Dao
interface SectionDao {
    @Query("SELECT * FROM document_sections WHERE documentId = :documentId ORDER BY orderIndex ASC")
    fun observeForDocument(documentId: String): Flow<List<DocumentSectionEntity>>

    @Query("SELECT * FROM document_sections WHERE documentId = :documentId ORDER BY orderIndex ASC")
    suspend fun getForDocument(documentId: String): List<DocumentSectionEntity>

    @Upsert
    suspend fun upsertAll(sections: List<DocumentSectionEntity>)

    @Query("DELETE FROM document_sections WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)
}

@Dao
interface SearchEntryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entries: List<SearchEntryEntity>)

    @Query("DELETE FROM search_entries WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun deleteForPage(documentId: String, pageIndex: Int)

    @Query("DELETE FROM search_entries WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)

    @Query("DELETE FROM search_entries WHERE documentId = :documentId AND blockId = :blockId")
    suspend fun deleteForBlock(documentId: String, blockId: String)

    @Query("SELECT COUNT(*) FROM search_entries WHERE documentId = :documentId")
    suspend fun countForDocument(documentId: String): Int

    @Query("SELECT * FROM search_entries WHERE documentId = :documentId ORDER BY pageIndex ASC, orderIndex ASC")
    suspend fun getForDocument(documentId: String): List<SearchEntryEntity>
}

@Dao
interface ReadingProgressDao {
    @Query("SELECT * FROM reading_progress WHERE documentId = :documentId")
    fun observe(documentId: String): Flow<ReadingProgressEntity?>

    @Query("SELECT * FROM reading_progress")
    fun observeAll(): Flow<List<ReadingProgressEntity>>

    @Query("SELECT * FROM reading_progress WHERE documentId = :documentId")
    suspend fun get(documentId: String): ReadingProgressEntity?

    @Upsert
    suspend fun upsert(progress: ReadingProgressEntity)

    @Query("DELETE FROM reading_progress WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE documentId = :documentId ORDER BY pageIndex ASC, createdAt ASC")
    fun observeForDocument(documentId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE id = :id")
    suspend fun getById(id: String): BookmarkEntity?

    @Upsert
    suspend fun upsert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations ORDER BY documentId ASC, pageIndex ASC, createdAt ASC")
    fun observeAll(): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE documentId = :documentId ORDER BY pageIndex ASC, createdAt ASC")
    fun observeForDocument(documentId: String): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE documentId = :documentId AND pageIndex = :pageIndex ORDER BY createdAt ASC")
    fun observeForPage(documentId: String, pageIndex: Int): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE documentId = :documentId ORDER BY pageIndex ASC, createdAt ASC")
    suspend fun getForDocument(documentId: String): List<AnnotationEntity>

    @Upsert
    suspend fun upsert(annotation: AnnotationEntity)

    @Query("DELETE FROM annotations WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TtsProgressDao {
    @Query("SELECT * FROM tts_progress WHERE documentId = :documentId")
    fun observe(documentId: String): Flow<TtsProgressEntity?>

    @Query("SELECT * FROM tts_progress ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<TtsProgressEntity>>

    @Query("SELECT * FROM tts_progress WHERE documentId = :documentId")
    suspend fun get(documentId: String): TtsProgressEntity?

    @Upsert
    suspend fun upsert(progress: TtsProgressEntity)

    @Query("DELETE FROM tts_progress WHERE documentId = :documentId")
    suspend fun clear(documentId: String)
}

@Dao
interface TtsSettingsDao {
    @Query("SELECT * FROM tts_settings")
    fun observeAll(): Flow<List<TtsSettingsEntity>>

    @Query("SELECT * FROM tts_settings WHERE languageTag = :languageTag")
    suspend fun get(languageTag: String): TtsSettingsEntity?

    @Upsert
    suspend fun upsert(settings: TtsSettingsEntity)
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY lastUsedAt DESC LIMIT 20")
    fun observeRecent(): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history WHERE query = :query COLLATE NOCASE LIMIT 1")
    suspend fun find(query: String): SearchHistoryEntity?

    @Query("SELECT * FROM search_history WHERE id = :id")
    suspend fun getById(id: Long): SearchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SearchHistoryEntity): Long

    @Query("UPDATE search_history SET lastUsedAt = :at, useCount = :useCount, query = :query WHERE id = :id")
    suspend fun update(id: Long, query: String, at: Long, useCount: Int)

    @Query("DELETE FROM search_history")
    suspend fun clear()

    @Query("DELETE FROM search_history WHERE id NOT IN (SELECT id FROM search_history ORDER BY lastUsedAt DESC LIMIT 20)")
    suspend fun trimToLimit()
}
