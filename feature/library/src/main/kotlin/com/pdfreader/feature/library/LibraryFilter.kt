package com.pdfreader.feature.library

import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.text.TextNormalizer

data class LibraryDocumentItem(
    val document: Document,
    val progress: ReadingProgress? = null,
) {
    val progressFraction: Float?
        get() {
            val total = document.pageCount ?: return null
            val p = progress ?: return null
            if (total <= 0) return null
            return ((p.pageIndex + p.pageProgress.coerceIn(0f, 1f)) / total).coerceIn(0f, 1f)
        }

    val isFinished: Boolean
        get() {
            val total = document.pageCount ?: return false
            return total > 0 && progress != null && progress.pageIndex >= total - 1 && progress.pageProgress >= 0.98f
        }
}

/** Pure filtering and sorting logic for the library, kept separate for unit testing. */
object LibraryFilter {

    fun matchesFilename(document: Document, query: String): Boolean {
        val q = TextNormalizer.normalizeForIndex(query)
        if (q.isEmpty()) return true
        return TextNormalizer.normalizeForIndex(document.displayName).contains(q)
    }

    fun sorted(documents: List<Document>, sort: LibrarySort): List<Document> = when (sort) {
        LibrarySort.NAME_ASC -> documents.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName })
        LibrarySort.NAME_DESC -> documents.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.displayName })
        LibrarySort.MODIFIED_DESC -> documents.sortedWith(compareByDescending<Document> { it.lastModified }.thenBy { it.displayName.lowercase() })
        LibrarySort.SIZE_DESC -> documents.sortedWith(compareByDescending<Document> { it.sizeBytes }.thenBy { it.displayName.lowercase() })
    }

    fun libraryItems(
        documents: List<Document>,
        progress: Map<String, ReadingProgress>,
        query: String,
        sort: LibrarySort,
    ): List<LibraryDocumentItem> =
        sorted(documents.filter { matchesFilename(it, query) }, sort).map { LibraryDocumentItem(it, progress[it.id]) }

    fun recentItems(documents: List<Document>, progress: Map<String, ReadingProgress>, limit: Int = 12): List<LibraryDocumentItem> =
        documents.filter { it.lastOpenedAt != null }
            .sortedByDescending { it.lastOpenedAt }
            .take(limit)
            .map { LibraryDocumentItem(it, progress[it.id]) }

    fun favoriteItems(documents: List<Document>, progress: Map<String, ReadingProgress>): List<LibraryDocumentItem> =
        documents.filter { it.isFavorite }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName })
            .map { LibraryDocumentItem(it, progress[it.id]) }
}
