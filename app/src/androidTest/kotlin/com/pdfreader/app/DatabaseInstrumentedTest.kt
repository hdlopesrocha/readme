package com.pdfreader.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.text.SearchEntries
import com.pdfreader.core.database.DatabaseMigrations
import com.pdfreader.core.database.PdfReaderDatabase
import com.pdfreader.core.database.RoomDocumentContentRepository
import com.pdfreader.core.database.RoomDocumentRepository
import com.pdfreader.core.database.RoomSearchRepository
import com.pdfreader.core.database.FtsIndex
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseInstrumentedTest {

    private lateinit var context: Context
    private lateinit var db: PdfReaderDatabase
    private lateinit var docRepo: RoomDocumentRepository
    private lateinit var contentRepo: RoomDocumentContentRepository
    private lateinit var searchRepo: RoomSearchRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PdfReaderDatabase::class.java)
            .setDriver(BundledSQLiteDriver())
            .allowMainThreadQueries()
            .build()
        val ftsIndex = FtsIndex(db)
        docRepo = RoomDocumentRepository(db)
        contentRepo = RoomDocumentContentRepository(db, ftsIndex)
        searchRepo = RoomSearchRepository(db, ftsIndex)
        runBlocking {
            docRepo.upsertDocuments(
                listOf(
                    Document(id = "doc1", uri = "content://doc/1", displayName = "Livro.pdf", sizeBytes = 10, lastModified = 1, folderId = 1, relativePath = "Livro.pdf", pageCount = 2),
                    Document(id = "doc2", uri = "content://doc/2", displayName = "Other.pdf", sizeBytes = 10, lastModified = 1, folderId = 1, relativePath = "Other.pdf", pageCount = 1),
                ),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun indexPage(documentId: String, pageIndex: Int, texts: List<String>, types: List<BlockType> = List(texts.size) { BlockType.PARAGRAPH }) {
        val blocks = texts.mapIndexed { i, t ->
            TextBlock("$documentId:p$pageIndex:b$i", documentId, pageIndex, i, t, types.getOrElse(i) { BlockType.PARAGRAPH }, PageRect(0.1f, 0.1f + i * 0.1f, 0.9f, 0.15f + i * 0.1f))
        }
        contentRepo.replacePageText(PageRecord(documentId = documentId, pageIndex = pageIndex, widthPoints = 595f, heightPoints = 842f, rotation = 0, hasTextLayer = true, charCount = 100, textExtractedAt = 1L), blocks, SearchEntries.forBlocks(documentId, pageIndex, blocks))
    }

    @Test
    fun fts5IsProvidedByTheBundledSqliteDriver() = runBlocking {
        // Stock Android's platform SQLite has no FTS5 module, so Room is configured with the
        // bundled SQLite driver; on it, FTS5 must actually be created and used.
        assertTrue("FTS5 should be available through the bundled SQLite driver", searchRepo.isFtsAvailable())
        assertTrue(FtsIndex(db).isTablePresent())
        indexPage("doc1", 0, listOf("Pesquisa funcional com índice FTS5 ativo."))
        assertTrue(searchRepo.search(SearchRequest("funcional")).any { it.blockId == "doc1:p0:b0" })
        assertTrue(searchRepo.search(SearchRequest("PESQUISA indice")).any { it.blockId == "doc1:p0:b0" })
    }

    @Test
    fun fullTextSearchIsCaseAndDiacriticInsensitiveAndRanksResults() = runBlocking {
        indexPage(
            "doc1", 0,
            listOf(
                "Capítulo 1 Introdução ao processamento incremental de texto",
                "A pesquisa local funciona sem ligação à Internet.",
                "Chapter 2 Incremental speech synthesis for large documents.",
            ),
            types = listOf(BlockType.HEADING, BlockType.PARAGRAPH, BlockType.PARAGRAPH),
        )
        indexPage("doc2", 0, listOf("Capítulo único noutro documento."), types = listOf(BlockType.HEADING))

        val capitulo = searchRepo.search(SearchRequest("capitulo"))
        assertTrue(capitulo.isNotEmpty())
        assertTrue(capitulo.all { it.originalText.contains("Capítulo", ignoreCase = true) })
        assertTrue(capitulo.any { it.documentId == "doc1" && it.blockId == "doc1:p0:b0" })
        assertTrue(capitulo.any { it.documentId == "doc2" })
        assertTrue("snippets keep original casing and highlight", capitulo.first { it.blockId == "doc1:p0:b0" }.snippet.contains("<b>Capítulo</b>"))

        val incremental = searchRepo.search(SearchRequest("INCREMENTAL"))
        assertEquals(setOf("doc1:p0:b0", "doc1:p0:b2"), incremental.map { it.blockId }.toSet())
        // Heading block is boosted above the paragraph containing the same term.
        assertTrue(incremental.first().blockId == "doc1:p0:b0")

        // Scoped to a single document.
        assertEquals(listOf("doc2"), searchRepo.search(SearchRequest("capitulo", documentId = "doc2")).map { it.documentId })
        assertTrue(searchRepo.search(SearchRequest("capitulo", documentId = "missing")).isEmpty())
    }

    @Test
    fun phraseSearchMatchesOnlyAdjacentWordsAndPrefixMatchesLastTerm() = runBlocking {
        indexPage(
            "doc1", 0,
            listOf(
                "O processamento incremental de texto começa cedo.",
                "Incremental speech synthesis for large documents.",
                "Processamento rápido e incremental.",
            ),
        )
        val phrase = searchRepo.search(SearchRequest("processamento incremental", phrase = true))
        assertEquals(listOf("doc1:p0:b0"), phrase.map { it.blockId })
        val quoted = searchRepo.search(SearchRequest("\"speech synthesis\""))
        assertEquals(listOf("doc1:p0:b1"), quoted.map { it.blockId })
        // Normal mode requires all terms, last term is a prefix ("synthes" matches "synthesis").
        val prefix = searchRepo.search(SearchRequest("incremental synthes"))
        assertEquals(listOf("doc1:p0:b1"), prefix.map { it.blockId })
        assertTrue(searchRepo.search(SearchRequest("inexistente")).isEmpty())
    }

    @Test
    fun likeFallbackWorksWhenFts5IsUnavailable() = runBlocking {
        // Simulate a SQLite build without FTS5: FTS setup is disabled, so no virtual table or
        // triggers exist and the repository must answer every query through the LIKE path.
        val disabled = FtsIndex(db, forceDisable = true)
        val content = RoomDocumentContentRepository(db, disabled)
        val search = RoomSearchRepository(db, disabled)
        assertFalse(search.isFtsAvailable())
        assertFalse(FtsIndex(db).isTablePresent())
        val blocks = listOf(
            TextBlock("doc1:p0:b0", "doc1", 0, 0, "Capítulo 1 Introdução ao processamento incremental", BlockType.PARAGRAPH, PageRect(0.1f, 0.1f, 0.9f, 0.2f)),
            TextBlock("doc1:p0:b1", "doc1", 0, 1, "Outra frase sem relação.", BlockType.PARAGRAPH, PageRect(0.1f, 0.3f, 0.9f, 0.4f)),
        )
        content.replacePageText(
            PageRecord(documentId = "doc1", pageIndex = 0, widthPoints = 595f, heightPoints = 842f, rotation = 0, hasTextLayer = true, charCount = 100, textExtractedAt = 1L),
            blocks,
            SearchEntries.forBlocks("doc1", 0, blocks),
        )
        assertEquals(listOf("doc1:p0:b0"), search.search(SearchRequest("capitulo processamento")).map { it.blockId })
        assertEquals(listOf("doc1:p0:b0"), search.search(SearchRequest("processamento incremental", phrase = true)).map { it.blockId })
        assertTrue(search.search(SearchRequest("processamento relação", phrase = true)).isEmpty())
    }

    @Test
    fun searchHistoryIsDeduplicatedAndTrimmed() = runBlocking {
        searchRepo.addHistory("Capítulo")
        searchRepo.addHistory("  capitulo  ")
        searchRepo.addHistory("outra pesquisa")
        val history = searchRepo.observeHistory().first()
        assertEquals(2, history.size)
        assertEquals("outra pesquisa", history.first().query)
        assertEquals(2, history.first { it.query.equals("capitulo", ignoreCase = true) }.useCount)
        for (i in 1..25) searchRepo.addHistory("consulta $i")
        val trimmed = searchRepo.observeHistory().first()
        assertEquals(20, trimmed.size)
        assertEquals("consulta 25", trimmed.first().query)
        searchRepo.clearHistory()
        assertTrue(searchRepo.observeHistory().first().isEmpty())
    }

    @Test
    fun deletingDerivedDataRemovesTextStructureAndSearchIndex() = runBlocking {
        indexPage("doc1", 0, listOf("Texto pesquisável sobre escrita incremental."))
        contentRepo.replaceSections("doc1", emptyList())
        assertTrue(searchRepo.search(SearchRequest("pesquisavel")).isNotEmpty())
        contentRepo.deleteDerivedData("doc1")
        assertTrue(searchRepo.search(SearchRequest("pesquisavel")).isEmpty())
        assertTrue(contentRepo.getBlocksForPage("doc1", 0).isEmpty())
        assertEquals(0, searchRepo.getDocumentIndexedEntryCount("doc1"))
    }

    @Test
    fun migrationFrom1To2PreservesDataAndAddsNewSchema() {
        val dbFile = java.io.File(context.cacheDir, "migration-test.db")
        runCatching { dbFile.delete() }
        val helper = androidx.room.testing.MigrationTestHelper(
            instrumentation = InstrumentationRegistry.getInstrumentation(),
            file = dbFile,
            driver = BundledSQLiteDriver(),
            databaseClass = PdfReaderDatabase::class,
        )
        helper.createDatabase(1).use { old ->
            old.execSQL(
                "INSERT INTO documents (id, uri, displayName, sizeBytes, lastModified, folderId, relativePath, title, author, pageCount, thumbnailPath, isFavorite, addedAt, lastOpenedAt, fingerprint, indexingState, accessible, textLayerAvailable, structureAt, source) " +
                    "VALUES ('d1','content://x','old.pdf',10,20,1,'old.pdf',NULL,NULL,NULL,NULL,0,5,NULL,NULL,'NONE',1,NULL,NULL,'SAF_TREE')",
            )
            old.execSQL(
                "INSERT INTO pages (documentId, pageIndex, widthPoints, heightPoints, rotation, hasTextLayer, charCount, textExtractedAt, ocrState, ocrAt) " +
                    "VALUES ('d1', 0, 595.0, 842.0, 0, 1, 100, 10, 'NOT_NEEDED', NULL)",
            )
        }
        helper.runMigrationsAndValidate(2, listOf(DatabaseMigrations.MIGRATION_1_2)).use { migrated ->
            migrated.prepare("SELECT displayName, lastIndexedAt FROM documents WHERE id='d1'").use { st ->
                assertTrue(st.step())
                assertEquals("old.pdf", st.getText(0))
                assertTrue("new column defaults to NULL", st.isNull(1))
            }
            migrated.prepare("SELECT ocrConfidence FROM pages WHERE documentId='d1'").use { st ->
                assertTrue(st.step())
                assertTrue(st.isNull(0))
            }
            migrated.execSQL("INSERT INTO search_history (query, lastUsedAt, useCount) VALUES ('teste', 1, 1)")
            migrated.prepare("SELECT COUNT(*) FROM search_history").use { st ->
                assertTrue(st.step())
                assertEquals(1L, st.getLong(0))
            }
        }
        runCatching { dbFile.delete() }
    }
}
