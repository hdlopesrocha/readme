package com.pdfreader.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.processing.PriorityProcessingCoordinator
import com.pdfreader.core.pdfengine.engine.PdfBoxTextExtractor
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.core.pdfengine.engine.PlatformPdfRendererEngine
import com.pdfreader.core.testing.FakeLogger
import com.pdfreader.core.testing.InMemoryDocumentContentRepository
import com.pdfreader.core.testing.InMemoryDocumentRepository
import com.pdfreader.feature.ocr.MlKitOcrProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrInstrumentedTest {

    @Test
    fun mlKitRecognisesTextOnRenderedPageAndCachesResult() = runBlocking<Unit> {
        val context: Context = ApplicationProvider.getApplicationContext()
        val pdf = createTestPdf(context, "ocr-test.pdf", pages = 2, linesPerPage = 4)
        val provider = TestFileProvider()
        val extractor = PdfBoxTextExtractor(context, provider)
        val engine = PlatformPdfRendererEngine(provider, extractor)
        val sessionManager = PdfSessionManager(engine)
        val docRepo = InMemoryDocumentRepository()
        val doc = com.pdfreader.core.testing.Fixtures.document(id = "ocr-doc").copy(uri = pdf.toURI().toString(), pageCount = 2)
        docRepo.seed(doc)
        val contentRepo = InMemoryDocumentContentRepository()
        val ocr = MlKitOcrProvider(
            context = context,
            engine = engine,
            sessionManager = sessionManager,
            documentRepository = docRepo,
            contentRepository = contentRepo,
            coordinator = PriorityProcessingCoordinator(),
            logger = FakeLogger(),
        )

        val result = ocr.recognizePage("ocr-doc", 0, Priority.P1)
        assertTrue("OCR should succeed: ${result.errorMessage}", result.succeeded)
        assertTrue("OCR should return blocks", result.blocks.isNotEmpty())
        val allText = result.blocks.joinToString(" ") { it.text }.uppercase()
        assertTrue("recognised text should contain a word from the generated page, was: $allText", allText.contains("ART") || allText.contains("READING") || allText.contains("CHAPTER") || allText.contains("PDF"))
        for (block in result.blocks) {
            assertTrue("OCR blocks are flagged", block.isOcr)
            assertTrue("normalised bounds: ${block.bounds}", block.bounds.left >= 0f && block.bounds.right <= 1.001f && block.bounds.top >= 0f && block.bounds.bottom <= 1.001f)
            assertTrue(block.bounds.width > 0f && block.bounds.height > 0f)
        }
        assertNotNull("ML Kit reports line confidence", result.averageConfidence)
        assertTrue(result.averageConfidence!! in 0f..1f)
        val stored = contentRepo.getPage("ocr-doc", 0)
        assertEquals(OcrState.DONE, stored?.ocrState)
        assertTrue(contentRepo.getBlocksForPage("ocr-doc", 0).isNotEmpty())

        // Second call is served from cache without changing the stored blocks.
        val cached = ocr.recognizePage("ocr-doc", 0, Priority.P2)
        assertTrue(cached.succeeded)
        assertEquals(result.blocks.map { it.text }, cached.blocks.map { it.text })

        pdf.delete()
    }
}
