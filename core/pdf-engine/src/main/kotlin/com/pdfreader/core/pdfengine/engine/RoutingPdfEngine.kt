package com.pdfreader.core.pdfengine.engine

import android.graphics.Bitmap
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.PdfMetadata
import com.pdfreader.core.common.model.PdfPageInfo
import com.pdfreader.core.common.model.TocEntry
import com.pdfreader.core.common.repository.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Selects the rendering backend according to user preference and falls back to the other
 * engine when opening fails (for example when PDFium's native library cannot be loaded on a
 * device or the file is rejected by one of the engines).
 */
@Singleton
class RoutingPdfEngine @Inject constructor(
    private val pdfium: Provider<PdfiumEngine>,
    private val platform: Provider<PlatformPdfRendererEngine>,
    private val preferences: PreferencesRepository,
) : PdfEngine {

    override val type: PdfEngineType = PdfEngineType.PDFIUM

    private fun engineFor(handle: PdfHandle): PdfEngine = when (handle.engineType) {
        PdfEngineType.PDFIUM -> pdfium.get()
        PdfEngineType.PLATFORM -> platform.get()
    }

    override suspend fun open(documentId: String, uri: String): PdfHandle {
        val preferPdfium = runCatching { preferences.preferences.first().preferPdfium }.getOrDefault(true)
        val order = if (preferPdfium) {
            listOf(pdfium.get(), platform.get())
        } else {
            listOf(platform.get(), pdfium.get())
        }
        var firstFailure: Throwable? = null
        for (engine in order) {
            try {
                return engine.open(documentId, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PdfPasswordProtectedException) {
                throw e
            } catch (e: Throwable) {
                if (firstFailure == null) firstFailure = e
            }
        }
        throw when (val failure = firstFailure) {
            is PdfEngineException -> PdfOpenException("No PDF engine could open the document: ${failure.message}", failure)
            else -> PdfOpenException("No PDF engine could open the document", failure)
        }
    }

    override fun pageCount(handle: PdfHandle): Int = engineFor(handle).pageCount(handle)

    override suspend fun pageInfo(handle: PdfHandle, pageIndex: Int): PdfPageInfo =
        engineFor(handle).pageInfo(handle, pageIndex)

    override suspend fun renderPage(handle: PdfHandle, request: PdfRenderRequest): Bitmap =
        engineFor(handle).renderPage(handle, request)

    override suspend fun extractPageText(handle: PdfHandle, pageIndex: Int): ExtractedPageText =
        engineFor(handle).extractPageText(handle, pageIndex)

    override suspend fun outline(handle: PdfHandle): List<TocEntry> = engineFor(handle).outline(handle)

    override fun metadata(handle: PdfHandle): PdfMetadata = engineFor(handle).metadata(handle)

    override suspend fun close(handle: PdfHandle) = engineFor(handle).close(handle)
}
