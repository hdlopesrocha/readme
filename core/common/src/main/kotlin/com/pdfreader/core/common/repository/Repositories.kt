package com.pdfreader.core.common.repository

import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.DocumentVersion
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.SearchEntry
import com.pdfreader.core.common.model.SearchHistoryEntry
import com.pdfreader.core.common.model.SearchHit
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsProgress
import com.pdfreader.core.common.model.TtsSettings
import com.pdfreader.core.common.model.UserPreferences
import kotlinx.coroutines.flow.Flow

interface FolderGrantRepository {
    fun observeFolders(): Flow<List<FolderGrant>>
    suspend fun getFolders(): List<FolderGrant>
    suspend fun getFolder(id: Long): FolderGrant?
    suspend fun addFolder(treeUri: String, displayName: String): Long
    suspend fun removeFolder(id: Long)
    suspend fun markFolderVerified(id: Long, accessible: Boolean, at: Long = System.currentTimeMillis())
}

interface DocumentRepository {
    fun observeAllDocuments(): Flow<List<Document>>
    fun observeDocumentsInFolder(folderId: Long?): Flow<List<Document>>
    fun observeRecents(limit: Int = 20): Flow<List<Document>>
    fun observeFavorites(): Flow<List<Document>>
    fun observeDocument(id: String): Flow<Document?>
    suspend fun getDocument(id: String): Document?
    suspend fun getDocuments(ids: List<String>): List<Document>
    suspend fun getDocumentsInFolder(folderId: Long): List<Document>
    suspend fun upsertDocuments(documents: List<Document>)
    suspend fun updateDocument(document: Document)
    suspend fun deleteDocuments(ids: List<String>)
    suspend fun setFavorite(id: String, favorite: Boolean)
    suspend fun markOpened(id: String, at: Long = System.currentTimeMillis())
    suspend fun updateThumbnail(id: String, path: String?)
    suspend fun updatePdfInfo(id: String, pageCount: Int, title: String?, author: String?)
    suspend fun updateIndexingState(id: String, state: IndexingState)
    suspend fun updateAccessibility(id: String, accessible: Boolean)
    suspend fun updateStructureState(id: String, structureAt: Long?, lastIndexedAt: Long? = null)
    suspend fun updateDocumentVersion(id: String, version: DocumentVersion)
    suspend fun updateTextLayerAvailability(id: String, available: Boolean?)
    suspend fun searchByFilename(query: String, limit: Int = 50): List<Document>
}

interface ReadingProgressRepository {
    fun observeProgress(documentId: String): Flow<ReadingProgress?>
    fun observeAllProgress(): Flow<List<ReadingProgress>>
    suspend fun getProgress(documentId: String): ReadingProgress?
    suspend fun saveProgress(progress: ReadingProgress)
}

interface DocumentContentRepository {
    suspend fun getPage(documentId: String, pageIndex: Int): PageRecord?
    suspend fun getPages(documentId: String): List<PageRecord>
    suspend fun upsertPage(page: PageRecord)
    suspend fun getBlocksForPage(documentId: String, pageIndex: Int): List<TextBlock>
    suspend fun getAllBlocks(documentId: String): List<TextBlock>
    suspend fun getBlocksForSection(documentId: String, sectionId: String, limit: Int = 8): List<TextBlock>

    /**
     * Atomically replaces the text state of a page: the page record, all text blocks of that
     * page and the corresponding search entries.
     */
    suspend fun replacePageText(
        page: PageRecord,
        blocks: List<TextBlock>,
        searchEntries: List<SearchEntry>,
    )

    suspend fun updateBlockType(documentId: String, blockId: String, type: BlockType)
    /** Removes the search entry of one block (e.g. once it is confirmed as a header/footer). */
    suspend fun deleteSearchEntryForBlock(documentId: String, blockId: String)
    suspend fun updatePageOcrState(documentId: String, pageIndex: Int, state: com.pdfreader.core.common.model.OcrState, confidence: Float?, at: Long?)
    suspend fun getSections(documentId: String): List<DocumentSection>
    fun observeSections(documentId: String): Flow<List<DocumentSection>>
    suspend fun replaceSections(documentId: String, sections: List<DocumentSection>)
    /** Assigns section ids to blocks by page range within the document. */
    suspend fun assignBlockSections(documentId: String, sections: List<DocumentSection>)

    /** Deletes text, OCR, structure and search derived data; keeps annotations, bookmarks and progress. */
    suspend fun deleteDerivedData(documentId: String)
}

interface SearchRepository {
    fun observeHistory(): Flow<List<SearchHistoryEntry>>
    suspend fun search(request: SearchRequest): List<SearchHit>
    suspend fun addHistory(query: String)
    suspend fun clearHistory()
    suspend fun isFtsAvailable(): Boolean
    suspend fun getDocumentIndexedEntryCount(documentId: String): Int
}

interface AnnotationRepository {
    fun observeAll(): Flow<List<Annotation>>
    fun observeForDocument(documentId: String): Flow<List<Annotation>>
    fun observeForPage(documentId: String, pageIndex: Int): Flow<List<Annotation>>
    suspend fun getForDocument(documentId: String): List<Annotation>
    suspend fun upsert(annotation: Annotation)
    suspend fun delete(id: String)
}

interface BookmarkRepository {
    fun observeForDocument(documentId: String): Flow<List<Bookmark>>
    fun observeAll(): Flow<List<Bookmark>>
    suspend fun get(id: String): Bookmark?
    suspend fun upsert(bookmark: Bookmark)
    suspend fun delete(id: String)
}

interface TtsProgressRepository {
    fun observe(documentId: String): Flow<TtsProgress?>
    fun observeAll(): Flow<List<TtsProgress>>
    suspend fun get(documentId: String): TtsProgress?
    suspend fun save(progress: TtsProgress)
    suspend fun clear(documentId: String)
}

interface TtsSettingsRepository {
    fun observeAll(): Flow<List<TtsSettings>>
    suspend fun get(languageTag: String): TtsSettings?
    suspend fun save(settings: TtsSettings)
}

interface PreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setThemeMode(mode: com.pdfreader.core.common.model.ThemeMode)
    suspend fun setReaderTheme(theme: com.pdfreader.core.common.model.ReaderTheme)
    suspend fun setDefaultViewerMode(mode: com.pdfreader.core.common.model.ViewerMode)
    suspend fun setDefaultSort(sort: com.pdfreader.core.common.model.LibrarySort)
    suspend fun setTtsSpeed(speed: Float)
    suspend fun setEnglishVariant(variant: com.pdfreader.core.common.model.SpeechLanguage)
    suspend fun setTtsBackend(backend: com.pdfreader.core.common.model.TtsBackendType)
    suspend fun setAutoContinue(enabled: Boolean)
    suspend fun setFollowPlayback(enabled: Boolean)
    suspend fun setPreferredVoice(language: com.pdfreader.core.common.model.SpeechLanguage, voiceName: String?)
    suspend fun setPreferredGender(language: com.pdfreader.core.common.model.SpeechLanguage, gender: com.pdfreader.core.common.model.VoiceGender)
    suspend fun setChunkLookahead(count: Int)
    suspend fun setPreferPdfium(prefer: Boolean)
    suspend fun setKeepScreenOn(enabled: Boolean)
    suspend fun setSpatialPreferences(value: com.pdfreader.core.common.model.SpatialPreferences)
}
