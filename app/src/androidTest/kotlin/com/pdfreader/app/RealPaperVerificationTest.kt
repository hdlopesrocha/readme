package com.pdfreader.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pdfreader.core.pdfengine.engine.PdfBoxTextExtractor
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.engine.PdfiumEngine
import com.pdfreader.feature.documentstructure.analysis.PageLines
import com.pdfreader.feature.documentstructure.analysis.StructureAccumulator
import com.pdfreader.feature.documentstructure.analysis.TextStructureAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Optional verification against a real two-column scientific paper. The test is skipped when
 * `real-paper.pdf` is not present in the app's external files directory; push one with
 *   adb push paper.pdf /sdcard/Android/data/com.pdfreader.app/files/real-paper.pdf
 * to exercise it. It checks that letter-spaced headings extract with correct word boundaries
 * and that numbered bibliography entries are not promoted to sections.
 */
@RunWith(AndroidJUnit4::class)
class RealPaperVerificationTest {

    @Test
    fun realPaperHeadingsAndSectionsAreClean() = runBlocking<Unit> {
        val context: Context = ApplicationProvider.getApplicationContext()
        val file = File(context.getExternalFilesDir(null), "real-paper.pdf")
        assumeTrue("real-paper.pdf fixture not present; skipping optional real-paper check", file.exists() && file.length() > 1024)
        val provider = TestFileProvider()
        val extractor = PdfBoxTextExtractor(context, provider)
        val pdfium = PdfiumEngine(context, provider, extractor)
        val uri = file.toURI().toString()
        val handle: PdfHandle = pdfium.open("real-paper", uri)
        try {
            val analyzer = TextStructureAnalyzer()
            val extracted = (0 until handle.pageCount).map { extractor.extract(handle, it) }
            val pageLines = extracted.map { PageLines(it.pageIndex, it.widthPoints, it.heightPoints, it.lines) }
            val profile = analyzer.buildProfile(pageLines.take(16))
            val accumulator = StructureAccumulator()
            val allHeadingTexts = ArrayList<String>()
            for (pl in pageLines) {
                val analysis = analyzer.analyzePage(pl, profile)
                accumulator.addPage(analysis)
                allHeadingTexts.addAll(analysis.headingCandidates.map { it.text })
            }
            val result = accumulator.finalize(pageLines.size)
            val sectionTitles = result.sections.map { it.title }
            android.util.Log.i("RealPaperTest", "Extracted heading candidates: $allHeadingTexts")
            android.util.Log.i("RealPaperTest", "Sections: $sectionTitles")

            assertTrue("expected reconstructed heading '2 Previous Work' in $allHeadingTexts", allHeadingTexts.any { it == "2 Previous Work" })
            assertTrue("expected reconstructed heading '2.1 Binary Segmented Data' in $allHeadingTexts", allHeadingTexts.any { it == "2.1 Binary Segmented Data" })
            assertTrue("expected reconstructed heading '3 Surface Nets' in $allHeadingTexts", allHeadingTexts.any { it == "3 Surface Nets" })
            assertTrue("expected 'References' heading to open a section", sectionTitles.any { it.equals("References", ignoreCase = true) || it == "References" })
            assertFalse("bibliography entries must not become sections: $sectionTitles", sectionTitles.any { Regex("^\\d+\\.\\s+[A-Z]\\.").containsMatchIn(it) })
        } finally {
            pdfium.close(handle)
        }
    }
}
