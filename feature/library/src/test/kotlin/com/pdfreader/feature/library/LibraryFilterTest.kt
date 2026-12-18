package com.pdfreader.feature.library

import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.common.model.ReadingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFilterTest {

    private fun doc(id: String, name: String, size: Long = 100, modified: Long = 1000, opened: Long? = null, favorite: Boolean = false, pages: Int? = 10) =
        Document(
            id = id, uri = "content://doc/$id", displayName = name, sizeBytes = size, lastModified = modified,
            folderId = 1L, relativePath = name, pageCount = pages, isFavorite = favorite, addedAt = 1, lastOpenedAt = opened,
        )

    private val docs = listOf(
        doc("a", "Capítulo 1.pdf", size = 300, modified = 100, opened = 50),
        doc("b", "alpha.pdf", size = 100, modified = 300, opened = 200, favorite = true),
        doc("c", "Zebra.pdf", size = 200, modified = 200, favorite = true),
        doc("d", "beta.pdf", size = 400, modified = 400),
    )

    @Test
    fun `sorting by name is case insensitive in both directions`() {
        assertEquals(listOf("b", "d", "a", "c"), LibraryFilter.sorted(docs, LibrarySort.NAME_ASC).map { it.id })
        assertEquals(listOf("c", "a", "d", "b"), LibraryFilter.sorted(docs, LibrarySort.NAME_DESC).map { it.id })
    }

    @Test
    fun `sorting by modification date and size are descending`() {
        assertEquals(listOf("d", "b", "c", "a"), LibraryFilter.sorted(docs, LibrarySort.MODIFIED_DESC).map { it.id })
        assertEquals(listOf("d", "a", "c", "b"), LibraryFilter.sorted(docs, LibrarySort.SIZE_DESC).map { it.id })
    }

    @Test
    fun `filename filter is case and diacritic insensitive`() {
        assertTrue(LibraryFilter.matchesFilename(docs[0], "capitulo"))
        assertTrue(LibraryFilter.matchesFilename(docs[0], "CAPÍTULO 1"))
        assertTrue(LibraryFilter.matchesFilename(docs[0], ".pdf"))
        assertFalse(LibraryFilter.matchesFilename(docs[1], "zebra"))
        assertTrue(LibraryFilter.matchesFilename(docs[1], "   "))
        val filtered = LibraryFilter.libraryItems(docs, emptyMap(), "capitulo", LibrarySort.NAME_ASC)
        assertEquals(listOf("a"), filtered.map { it.document.id })
    }

    @Test
    fun `recent and favourite lists are ordered and carry progress`() {
        val progress = mapOf("b" to ReadingProgress("b", 4, 0.5f, null, 1))
        val recent = LibraryFilter.recentItems(docs, progress, limit = 10)
        assertEquals(listOf("b", "a"), recent.map { it.document.id })
        assertEquals(0.45f, recent.first().progressFraction!!, 0.0001f)
        assertFalse(recent.first().isFinished)
        val favorites = LibraryFilter.favoriteItems(docs, progress)
        assertEquals(listOf("b", "c"), favorites.map { it.document.id })
    }

    @Test
    fun `finished detection uses last page and page progress`() {
        val item = LibraryDocumentItem(doc("x", "x.pdf", pages = 10), ReadingProgress("x", 9, 0.99f, null, 1))
        assertTrue(item.isFinished)
        val almost = LibraryDocumentItem(doc("y", "y.pdf", pages = 10), ReadingProgress("y", 9, 0.2f, null, 1))
        assertFalse(almost.isFinished)
        val unknownPages = LibraryDocumentItem(doc("z", "z.pdf", pages = null), ReadingProgress("z", 9, 1f, null, 1))
        assertFalse(unknownPages.isFinished)
    }
}
