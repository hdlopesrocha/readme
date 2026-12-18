package com.pdfreader.core.pdfengine.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reference-counted cache of open documents. Tile rendering, text extraction, OCR and TTS
 * share one engine handle per file. At most [maxOpenDocuments] documents are kept open;
 * unreferenced handles are evicted least-recently-used first.
 */
@Singleton
class PdfSessionManager @Inject constructor(
    private val engine: PdfEngine,
) {
    private class Entry(val handle: PdfHandle, var refCount: Int = 0)

    private val mutex = Mutex()
    private val entries = object : LinkedHashMap<String, Entry>(4, 0.75f, true) {}

    suspend fun acquire(documentId: String, uri: String): PdfHandle {
        var toClose: List<PdfHandle> = emptyList()
        var handle: PdfHandle? = null
        mutex.withLock {
            val existing = entries[documentId]
            if (existing != null && existing.handle.uri == uri) {
                existing.refCount++
                handle = existing.handle
                return@withLock
            }
            if (existing != null) {
                entries.remove(documentId)
                if (existing.refCount == 0) toClose = toClose + existing.handle
            }
            handle = engine.open(documentId, uri)
            entries[documentId] = Entry(handle!!, 1)
            val idle = entries.entries.filter { it.value.refCount == 0 }.map { it.key }
            val closeNow = ArrayList<PdfHandle>()
            for (key in idle) {
                if (entries.size <= maxOpenDocuments) break
                entries.remove(key)?.let { closeNow.add(it.handle) }
            }
            toClose = toClose + closeNow
        }
        toClose.forEach { h -> runCatching { engine.close(h) } }
        return handle!!
    }

    suspend fun release(handle: PdfHandle) {
        mutex.withLock {
            val entry = entries[handle.documentId]
            if (entry != null && entry.handle === handle) {
                entry.refCount = (entry.refCount - 1).coerceAtLeast(0)
            }
        }
    }

    /** Force-closes the document, e.g. when it changed on disk or was removed. */
    suspend fun closeDocument(documentId: String) {
        val handle = mutex.withLock { entries.remove(documentId)?.handle }
        if (handle != null) runCatching { engine.close(handle) }
    }

    suspend fun closeAll() {
        val handles = mutex.withLock {
            val list = entries.values.map { it.handle }
            entries.clear()
            list
        }
        handles.forEach { runCatching { engine.close(it) } }
    }

    suspend fun openDocumentIds(): List<String> = mutex.withLock { entries.keys.toList() }

    suspend fun <T> withHandle(documentId: String, uri: String, block: suspend (PdfHandle) -> T): T {
        val handle = acquire(documentId, uri)
        try {
            return block(handle)
        } finally {
            release(handle)
        }
    }

    companion object {
        const val maxOpenDocuments = 2
    }
}
