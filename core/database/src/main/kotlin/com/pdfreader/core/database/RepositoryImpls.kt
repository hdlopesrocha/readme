package com.pdfreader.core.database

import androidx.room.Transactor
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteStatement
import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.DocumentVersion
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.SearchEntry
import com.pdfreader.core.common.model.SearchHistoryEntry
import com.pdfreader.core.common.model.SearchHit
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsProgress
import com.pdfreader.core.common.model.TtsSettings
import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.FolderGrantRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.SearchRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.core.common.repository.TtsSettingsRepository
import com.pdfreader.core.common.text.SearchQueryBuilder
import com.pdfreader.core.common.text.SearchSnippetBuilder
import com.pdfreader.core.common.text.TextNormalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp

/**
 * Runs [block] inside an immediate write transaction on the bundled SQLite driver. DAO calls
 * made inside the block reuse the confined writer connection. (Room's deprecated
 * RoomDatabase.withTransaction is not available in driver mode.)
 */
internal suspend fun <R> PdfReaderDatabase.writeTx(block: suspend () -> R): R =
    useWriterConnection { transactor ->
        transactor.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) { block() }
    }

@Singleton
class RoomFolderGrantRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : FolderGrantRepository {
    private val dao = db.folderGrantDao()

    override fun observeFolders(): Flow<List<FolderGrant>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun getFolders(): List<FolderGrant> = dao.getAll().map { it.toDomain() }
    override suspend fun getFolder(id: Long): FolderGrant? = dao.getById(id)?.toDomain()
    override suspend fun addFolder(treeUri: String, displayName: String): Long {
        dao.getByUri(treeUri)?.let { return it.id }
        return dao.insert(
            FolderGrantEntity(
                treeUri = treeUri,
                displayName = displayName,
                addedAt = System.currentTimeMillis(),
                lastVerifiedAt = null,
                accessible = true,
            ),
        )
    }

    override suspend fun removeFolder(id: Long) {
        db.writeTx {
            db.documentDao().deleteByFolder(id)
            dao.deleteById(id)
        }
    }

    override suspend fun markFolderVerified(id: Long, accessible: Boolean, at: Long) {
        dao.updateVerified(id, accessible, at)
    }
}

@Singleton
class RoomDocumentRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : DocumentRepository {
    private val dao = db.documentDao()

    override fun observeAllDocuments(): Flow<List<Document>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override fun observeDocumentsInFolder(folderId: Long?): Flow<List<Document>> =
        if (folderId == null) observeAllDocuments()
        else dao.observeInFolder(folderId).map { list -> list.map { it.toDomain() } }

    override fun observeRecents(limit: Int): Flow<List<Document>> = dao.observeRecents(limit).map { list -> list.map { it.toDomain() } }
    override fun observeFavorites(): Flow<List<Document>> = dao.observeFavorites().map { list -> list.map { it.toDomain() } }
    override fun observeDocument(id: String): Flow<Document?> = dao.observeById(id).map { it?.toDomain() }
    override suspend fun getDocument(id: String): Document? = dao.getById(id)?.toDomain()
    override suspend fun getDocuments(ids: List<String>): List<Document> = dao.getByIds(ids).map { it.toDomain() }
    override suspend fun getDocumentsInFolder(folderId: Long): List<Document> = dao.getByFolder(folderId).map { it.toDomain() }
    override suspend fun upsertDocuments(documents: List<Document>) {
        if (documents.isNotEmpty()) dao.upsertAll(documents.map { it.toEntity() })
    }

    override suspend fun updateDocument(document: Document) = dao.upsert(document.toEntity())
    override suspend fun deleteDocuments(ids: List<String>) {
        if (ids.isNotEmpty()) dao.deleteByIds(ids)
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) = dao.setFavorite(id, favorite)
    override suspend fun markOpened(id: String, at: Long) = dao.markOpened(id, at)
    override suspend fun updateThumbnail(id: String, path: String?) = dao.updateThumbnail(id, path)
    override suspend fun updatePdfInfo(id: String, pageCount: Int, title: String?, author: String?) =
        dao.updatePdfInfo(id, pageCount, title, author)

    override suspend fun updateIndexingState(id: String, state: IndexingState) = dao.updateIndexingState(id, state.name)
    override suspend fun updateAccessibility(id: String, accessible: Boolean) = dao.updateAccessibility(id, accessible)
    override suspend fun updateStructureState(id: String, structureAt: Long?, lastIndexedAt: Long?) =
        dao.updateStructureState(id, structureAt, lastIndexedAt)

    override suspend fun updateDocumentVersion(id: String, version: DocumentVersion) =
        dao.updateVersion(id, version.sizeBytes, version.lastModified, version.fingerprint)

    override suspend fun updateTextLayerAvailability(id: String, available: Boolean?) = dao.updateTextLayer(id, available)
    override suspend fun searchByFilename(query: String, limit: Int): List<Document> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return dao.searchByFilename(q, limit).map { it.toDomain() }
    }
}

@Singleton
class RoomReadingProgressRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : ReadingProgressRepository {
    private val dao = db.readingProgressDao()
    override fun observeProgress(documentId: String): Flow<ReadingProgress?> = dao.observe(documentId).map { it?.toDomain() }
    override fun observeAllProgress(): Flow<List<ReadingProgress>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun getProgress(documentId: String): ReadingProgress? = dao.get(documentId)?.toDomain()
    override suspend fun saveProgress(progress: ReadingProgress) = dao.upsert(progress.toEntity())
}

@Singleton
class RoomDocumentContentRepository @Inject constructor(
    private val db: PdfReaderDatabase,
    private val ftsIndex: FtsIndex,
) : DocumentContentRepository {
    private val pageDao = db.pageDao()
    private val blockDao = db.textBlockDao()
    private val sectionDao = db.sectionDao()
    private val searchDao = db.searchEntryDao()
    private val docDao = db.documentDao()

    override suspend fun getPage(documentId: String, pageIndex: Int): PageRecord? = pageDao.get(documentId, pageIndex)?.toDomain()
    override suspend fun getPages(documentId: String): List<PageRecord> = pageDao.getForDocument(documentId).map { it.toDomain() }
    override suspend fun upsertPage(page: PageRecord) = pageDao.upsert(page.toEntity())
    override suspend fun getBlocksForPage(documentId: String, pageIndex: Int): List<TextBlock> =
        blockDao.getForPage(documentId, pageIndex).map { it.toDomain() }

    override suspend fun getAllBlocks(documentId: String): List<TextBlock> =
        blockDao.getForDocument(documentId).map { it.toDomain() }

    override suspend fun getBlocksForSection(documentId: String, sectionId: String, limit: Int): List<TextBlock> =
        blockDao.getForSection(documentId, sectionId, limit).map { it.toDomain() }

    override suspend fun replacePageText(page: PageRecord, blocks: List<TextBlock>, searchEntries: List<SearchEntry>) {
        // Make sure the FTS triggers exist before search entries are written (no-op when FTS is unavailable).
        ftsIndex.ensureReady()
        db.writeTx {
            blockDao.deleteForPage(page.documentId, page.pageIndex)
            searchDao.deleteForPage(page.documentId, page.pageIndex)
            pageDao.upsert(page.toEntity())
            if (blocks.isNotEmpty()) blockDao.upsertAll(blocks.map { it.toEntity() })
            if (searchEntries.isNotEmpty()) searchDao.insertAll(searchEntries.map { it.toEntity() })
        }
    }

    override suspend fun updateBlockType(documentId: String, blockId: String, type: BlockType) =
        blockDao.updateType(documentId, blockId, type.name)

    override suspend fun deleteSearchEntryForBlock(documentId: String, blockId: String) =
        searchDao.deleteForBlock(documentId, blockId)

    override suspend fun updatePageOcrState(documentId: String, pageIndex: Int, state: OcrState, confidence: Float?, at: Long?) =
        pageDao.updateOcrState(documentId, pageIndex, state.name, confidence, at)

    override suspend fun getSections(documentId: String): List<DocumentSection> =
        sectionDao.getForDocument(documentId).map { it.toDomain() }

    override fun observeSections(documentId: String): Flow<List<DocumentSection>> =
        sectionDao.observeForDocument(documentId).map { list -> list.map { it.toDomain() } }

    override suspend fun replaceSections(documentId: String, sections: List<DocumentSection>) {
        db.writeTx {
            sectionDao.deleteForDocument(documentId)
            if (sections.isNotEmpty()) sectionDao.upsertAll(sections.map { it.toEntity() })
        }
    }

    override suspend fun assignBlockSections(documentId: String, sections: List<DocumentSection>) {
        db.writeTx {
            blockDao.clearSections(documentId)
            // Parent sections are applied first; later/deeper sections override their range.
            sections.sortedWith(compareBy({ it.startPage }, { it.orderIndex })).forEach { section ->
                blockDao.assignSectionRange(documentId, section.id, section.startPage, section.endPage)
            }
        }
    }

    override suspend fun deleteDerivedData(documentId: String) {
        // Triggers must be in place before entries are deleted so the FTS index stays in sync.
        ftsIndex.ensureReady()
        db.writeTx {
            searchDao.deleteForDocument(documentId)
            blockDao.deleteForDocument(documentId)
            sectionDao.deleteForDocument(documentId)
            pageDao.deleteForDocument(documentId)
            docDao.resetDerivedState(documentId)
        }
    }
}

@Singleton
class RoomAnnotationRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : AnnotationRepository {
    private val dao = db.annotationDao()
    override fun observeAll(): Flow<List<Annotation>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override fun observeForDocument(documentId: String): Flow<List<Annotation>> =
        dao.observeForDocument(documentId).map { list -> list.map { it.toDomain() } }

    override fun observeForPage(documentId: String, pageIndex: Int): Flow<List<Annotation>> =
        dao.observeForPage(documentId, pageIndex).map { list -> list.map { it.toDomain() } }

    override suspend fun getForDocument(documentId: String): List<Annotation> = dao.getForDocument(documentId).map { it.toDomain() }
    override suspend fun upsert(annotation: Annotation) = dao.upsert(annotation.toEntity())
    override suspend fun delete(id: String) = dao.deleteById(id)
}

@Singleton
class RoomBookmarkRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : BookmarkRepository {
    private val dao = db.bookmarkDao()
    override fun observeForDocument(documentId: String): Flow<List<Bookmark>> =
        dao.observeForDocument(documentId).map { list -> list.map { it.toDomain() } }

    override fun observeAll(): Flow<List<Bookmark>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun get(id: String): Bookmark? = dao.getById(id)?.toDomain()
    override suspend fun upsert(bookmark: Bookmark) = dao.upsert(bookmark.toEntity())
    override suspend fun delete(id: String) = dao.deleteById(id)
}

@Singleton
class RoomTtsProgressRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : TtsProgressRepository {
    private val dao = db.ttsProgressDao()
    override fun observe(documentId: String): Flow<TtsProgress?> = dao.observe(documentId).map { it?.toDomain() }
    override fun observeAll(): Flow<List<TtsProgress>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun get(documentId: String): TtsProgress? = dao.get(documentId)?.toDomain()
    override suspend fun save(progress: TtsProgress) = dao.upsert(progress.toEntity())
    override suspend fun clear(documentId: String) = dao.clear(documentId)
}

@Singleton
class RoomTtsSettingsRepository @Inject constructor(
    private val db: PdfReaderDatabase,
) : TtsSettingsRepository {
    private val dao = db.ttsSettingsDao()
    override fun observeAll(): Flow<List<TtsSettings>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
    override suspend fun get(languageTag: String): TtsSettings? = dao.get(languageTag)?.toDomain()
    override suspend fun save(settings: TtsSettings) = dao.upsert(settings.toEntity())
}

/**
 * Local full-text search. Uses SQLite FTS5 with bm25 ranking when available and a LIKE
 * fallback over the same normalised text when the SQLite build lacks FTS5. Snippets are
 * generated from the original text on the client side so they keep the original casing
 * and accents.
 */
@Singleton
class RoomSearchRepository @Inject constructor(
    private val db: PdfReaderDatabase,
    private val ftsIndex: FtsIndex,
) : SearchRepository {
    private val historyDao = db.searchHistoryDao()
    private val documentDao = db.documentDao()

    override fun observeHistory(): Flow<List<SearchHistoryEntry>> =
        historyDao.observeRecent().map { list -> list.map { it.toDomain() } }

    override suspend fun isFtsAvailable(): Boolean =
        runCatching { ftsIndex.ensureReady() }.getOrDefault(false)

    override suspend fun getDocumentIndexedEntryCount(documentId: String): Int =
        db.searchEntryDao().countForDocument(documentId)

    override suspend fun addHistory(query: String) {
        val trimmed = TextNormalizer.collapseWhitespace(query)
        if (trimmed.isEmpty()) return
        val now = System.currentTimeMillis()
        db.writeTx {
            val normalized = TextNormalizer.normalizeForIndex(trimmed)
            var existing = historyDao.find(trimmed)
            if (existing == null) {
                // Deduplicate accent- and case-insensitively ("Capítulo" and "capitulo").
                existing = historyDao.observeRecent().first().firstOrNull {
                    TextNormalizer.normalizeForIndex(it.query) == normalized
                }
            }
            if (existing != null) {
                historyDao.update(existing.id, trimmed, now, existing.useCount + 1)
            } else {
                historyDao.insert(SearchHistoryEntity(query = trimmed, lastUsedAt = now, useCount = 1))
            }
            historyDao.trimToLimit()
        }
    }

    override suspend fun clearHistory() = historyDao.clear()

    private data class RawRow(
        val documentId: String,
        val pageIndex: Int,
        val sectionId: String?,
        val blockId: String,
        val originalText: String,
        val blockType: String?,
        val rawScore: Float,
    )

    override suspend fun search(request: SearchRequest): List<SearchHit> {
        val parsed = SearchQueryBuilder.parse(request.query, request.phrase) ?: return emptyList()
        val terms = parsed.terms
        val phraseMode = parsed.phraseMode
        val useFts = isFtsAvailable()
        val rows = if (useFts) {
            runCatching { queryFts(parsed, request.documentId) }.getOrElse { emptyList() }
        } else {
            queryLike(parsed, request.documentId)
        }
        if (rows.isEmpty()) return emptyList()

        val now = System.currentTimeMillis()
        val recency: Map<String, Long?> = documentDao.getByIds(rows.map { it.documentId }.distinct())
            .associate { it.id to it.lastOpenedAt }
        val phrase = parsed.phrase

        val hits = rows.map { row ->
            val normalized = TextNormalizer.normalizeForIndex(row.originalText)
            val occurrences = terms.sumOf { countOccurrences(normalized, it) }
            val base = if (useFts) -row.rawScore else occurrences.toFloat().coerceAtLeast(1f)
            val headingBoost = if (row.blockType == BlockType.HEADING.name || row.blockType == BlockType.TITLE.name) 1.5f else 0.0f
            val phraseBoost = if ((terms.size > 1 || phraseMode) && normalized.contains(phrase)) 2.0f else 0.0f
            val lastOpened = recency[row.documentId]
            val recencyBoost = if (lastOpened != null) {
                val days = (now - lastOpened).coerceAtLeast(0L) / 86_400_000.0
                (0.5 * exp(-days / 30.0)).toFloat()
            } else {
                0f
            }
            val score = base + headingBoost + phraseBoost + recencyBoost + minOf(occurrences, 10) * 0.05f
            SearchHit(
                documentId = row.documentId,
                pageIndex = row.pageIndex,
                sectionId = row.sectionId,
                blockId = row.blockId,
                originalText = row.originalText,
                snippet = SearchSnippetBuilder.build(row.originalText, terms),
                score = score,
            )
        }
        return hits
            .sortedWith(compareByDescending<SearchHit> { it.score }.thenBy { it.documentId }.thenBy { it.pageIndex })
            .take(request.limit.coerceIn(1, 200))
    }

    private suspend fun queryFts(parsed: SearchQueryBuilder.ParsedQuery, documentId: String?): List<RawRow> {
        val match = parsed.ftsMatch ?: return emptyList()
        val sql = buildString {
            append("SELECT e.documentId, e.pageIndex, e.sectionId, e.blockId, e.originalText, b.type AS blockType, ")
            append("bm25(search_fts) AS score_raw ")
            append("FROM search_fts JOIN search_entries e ON e.id = search_fts.rowid ")
            append("LEFT JOIN text_blocks b ON b.id = e.blockId ")
            append("WHERE search_fts MATCH ? ")
            if (documentId != null) append("AND e.documentId = ? ")
            append("ORDER BY score_raw LIMIT 200")
        }
        val args: List<Any?> = if (documentId != null) listOf(match, documentId) else listOf(match)
        return readRows(sql, args, hasRank = true)
    }

    private suspend fun queryLike(parsed: SearchQueryBuilder.ParsedQuery, documentId: String?): List<RawRow> {
        val conditions = ArrayList<String>()
        val args = ArrayList<Any?>()
        for (pattern in parsed.likePatterns) {
            conditions.add("e.searchableText LIKE ? ESCAPE '\\'")
            args.add(pattern)
        }
        if (conditions.isEmpty()) return emptyList()
        if (documentId != null) {
            conditions.add("e.documentId = ?")
            args.add(documentId)
        }
        val sql = "SELECT e.documentId, e.pageIndex, e.sectionId, e.blockId, e.originalText, b.type AS blockType, 0.0 AS score_raw " +
            "FROM search_entries e LEFT JOIN text_blocks b ON b.id = e.blockId " +
            "WHERE ${conditions.joinToString(" AND ")} " +
            "ORDER BY e.documentId, e.pageIndex, e.orderIndex LIMIT 200"
        return readRows(sql, args, hasRank = false)
    }

    private suspend fun readRows(sql: String, args: List<Any?>, hasRank: Boolean): List<RawRow> {
        val rows = ArrayList<RawRow>()
        ftsIndex.query(sql, args) { statement ->
            readRowsFrom(statement, hasRank, rows)
        }
        return rows
    }

    private fun readRowsFrom(statement: SQLiteStatement, hasRank: Boolean, rows: MutableList<RawRow>) {
        // Column order is fixed by queryFts/queryLike: documentId, pageIndex, sectionId, blockId,
        // originalText, blockType, score_raw.
        while (statement.step()) {
            rows.add(
                RawRow(
                    documentId = statement.getText(0),
                    pageIndex = statement.getLong(1).toInt(),
                    sectionId = if (statement.isNull(2)) null else statement.getText(2),
                    blockId = statement.getText(3),
                    originalText = statement.getText(4),
                    blockType = if (statement.isNull(5)) null else statement.getText(5),
                    rawScore = if (hasRank) statement.getDouble(6).toFloat() else 0f,
                ),
            )
        }
    }

    private fun countOccurrences(haystack: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var from = 0
        while (true) {
            val idx = haystack.indexOf(needle, from)
            if (idx < 0) break
            count++
            from = idx + needle.length
        }
        return count
    }
}
