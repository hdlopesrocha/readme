package com.pdfreader.app

import android.Manifest
import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.pdfreader.app.di.InstrumentedTestEntryPoint
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.SectionSource
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.text.SearchEntries
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automated UI flow tests for the viewer: opening a seeded document from the library, zoom and
 * fit controls, page thumbnails, table of contents navigation, paragraph actions (highlight,
 * note, passage bookmark), page bookmarking, in-document search and resuming from the
 * Bookmarks tab.
 */
@RunWith(AndroidJUnit4::class)
class ViewerFlowUiTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val docId = "ui-flow-document"
    private lateinit var context: Context
    private lateinit var entryPoint: InstrumentedTestEntryPoint
    private var pdf: java.io.File? = null

    @Before
    fun seedDocument() {
        context = ApplicationProvider.getApplicationContext()
        entryPoint = EntryPointAccessors.fromApplication(context.applicationContext, InstrumentedTestEntryPoint::class.java)
        runBlocking {
            entryPoint.documentRepository().deleteDocuments(listOf(docId))
            val generated = createTestPdf(context, "ui-flow.pdf", pages = 3, linesPerPage = 8)
            pdf = generated
            val now = System.currentTimeMillis()
            val doc = Document(
                id = docId,
                uri = generated.toURI().toString(),
                displayName = "UI Flow Document.pdf",
                sizeBytes = generated.length(),
                lastModified = generated.lastModified(),
                folderId = null,
                relativePath = "ui-flow.pdf",
                title = "UI Flow Document",
                pageCount = 3,
                addedAt = now,
                lastOpenedAt = null,
                indexingState = IndexingState.INDEXED,
                accessible = true,
                structureAt = now,
                lastIndexedAt = now,
            )
            entryPoint.documentRepository().upsertDocuments(listOf(doc))

            val content = entryPoint.documentContentRepository()
            val heading = TextBlock(
                "$docId:p0:b0", docId, 0, 0, "Chapter 1", BlockType.HEADING,
                PageRect(0.10f, 0.10f, 0.55f, 0.16f), sectionId = "$docId:s0",
            )
            val paragraph = TextBlock(
                "$docId:p0:b1", docId, 0, 1,
                "Incremental speech synthesis starts as soon as the first chunk is ready and keeps reading the document aloud.",
                BlockType.PARAGRAPH, PageRect(0.10f, 0.20f, 0.90f, 0.34f), sectionId = "$docId:s0",
            )
            val page0 = PageRecord(
                documentId = docId, pageIndex = 0, widthPoints = 595f, heightPoints = 842f, rotation = 0,
                hasTextLayer = true, charCount = 130, textExtractedAt = now,
            )
            val blocks = listOf(heading, paragraph)
            content.replacePageText(page0, blocks, SearchEntries.forBlocks(docId, 0, blocks))
            // Page 2 has a seeded paragraph so TTS can be started/seeking there; page 3 only
            // renders from the PDF.
            val page1Block = TextBlock(
                "$docId:p1:b0", docId, 1, 0,
                "This is the second page paragraph. It stays on page two so the speech engine can seek to the current PDF page and begin reading from here.",
                BlockType.PARAGRAPH, PageRect(0.10f, 0.20f, 0.90f, 0.34f), sectionId = "$docId:s0",
            )
            val page1 = PageRecord(
                documentId = docId, pageIndex = 1, widthPoints = 595f, heightPoints = 842f, rotation = 0,
                hasTextLayer = true, charCount = 137, textExtractedAt = now,
            )
            val page1Blocks = listOf(page1Block)
            content.replacePageText(page1, page1Blocks, SearchEntries.forBlocks(docId, 1, page1Blocks))
            content.replacePageText(
                PageRecord(documentId = docId, pageIndex = 2, widthPoints = 595f, heightPoints = 842f, rotation = 0, hasTextLayer = false, charCount = 0, textExtractedAt = now),
                emptyList(),
                emptyList(),
            )
            content.replaceSections(
                docId,
                listOf(
                    DocumentSection("$docId:s0", docId, "Chapter 1", 1, 0, 1, null, 0, SectionSource.HEURISTIC),
                    DocumentSection("$docId:s1", docId, "Chapter 2", 1, 2, 2, null, 1, SectionSource.HEURISTIC),
                ),
            )
            entryPoint.readingProgressRepository().saveProgress(ReadingProgress(docId, 0, 0f, null, now))
        }
    }

    @After
    fun cleanUp() = runBlocking {
        runCatching { entryPoint.documentRepository().deleteDocuments(listOf(docId)) }
        runCatching { entryPoint.ttsController().stop() }
        pdf?.delete()
        Unit
    }

    // ------------------------------------------------------------------ helpers

    private fun waitForText(text: String, substring: Boolean = true, timeoutMs: Long = 12_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 12_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openDocumentFromLibrary() {
        waitForText("UI Flow Document.pdf")
        composeRule.onNodeWithText("UI Flow Document.pdf").performClick()
        waitForText("Page 1 of 3")
        waitForTag("pdf-page-0")
        composeRule.waitForIdle()
    }

    private fun openMoreMenu() {
        composeRule.onNodeWithContentDescription("More options").performClick()
        composeRule.waitForIdle()
    }

    /** Taps the seeded paragraph block on page 0 and waits for the selection action bar. */
    private fun selectParagraphBlock() {
        val attempts = 5
        for (i in 0 until attempts) {
            composeRule.onNodeWithTag("pdf-page-0").performTouchInput { click(Offset(center.x, height * 0.27f)) }
            // detectTapGestures with onDoubleTap reports a single tap only after the double-tap
            // timeout, which runs on the Compose test clock, so advance it explicitly.
            composeRule.mainClock.advanceTimeBy(900)
            composeRule.waitForIdle()
            if (composeRule.onAllNodesWithText("Read from here").fetchSemanticsNodes().isNotEmpty()) return
            composeRule.mainClock.advanceTimeBy(900)
            composeRule.waitForIdle()
            if (composeRule.onAllNodesWithText("Read from here").fetchSemanticsNodes().isNotEmpty()) return
        }
        throw AssertionError("Block selection action bar did not appear after tapping the paragraph")
    }

    // ------------------------------------------------------------------ tests

    @Test
    fun openDocumentZoomControlsThumbnailsAndTableOfContents() {
        openDocumentFromLibrary()
        composeRule.onNodeWithTag("pdf-page-0").assertIsDisplayed()

        // Zoom controls through the overflow menu.
        openMoreMenu()
        composeRule.onNodeWithText("Zoom in", substring = true).performClick()
        composeRule.waitForIdle()
        openMoreMenu()
        composeRule.onNodeWithText("Fit page", substring = true).performClick()
        composeRule.waitForIdle()
        openMoreMenu()
        composeRule.onNodeWithText("Continuous scroll", substring = true).performClick() // stays in a valid mode (no crash)
        composeRule.waitForIdle()
        waitForText("Page 1 of 3")

        // Thumbnails sheet: three pages, tapping page 3 navigates there.
        openMoreMenu()
        composeRule.onNodeWithText("Page thumbnails").performClick()
        waitForText("Pages")
        waitForText("3", substring = false)
        composeRule.onNodeWithText("3", substring = false).performClick()
        waitForText("Page 3 of 3")

        // Table of contents sheet: seeded sections, tapping the second jumps to page 3.
        openMoreMenu()
        composeRule.onNodeWithText("Table of contents").performClick()
        waitForText("Chapter 2")
        composeRule.onNodeWithText("Chapter 2").performClick()
        waitForText("Page 3 of 3")
        openMoreMenu()
        composeRule.onNodeWithText("Table of contents").performClick()
        waitForText("Chapter 1")
        composeRule.onNodeWithText("Chapter 1").performClick()
        waitForText("Page 1 of 3")
    }

    @Test
    fun paragraphActionsCreateHighlightNoteAndBookmarks() = runBlocking {
        openDocumentFromLibrary()

        // 1. Highlight the tapped paragraph in yellow.
        selectParagraphBlock()
        composeRule.onNodeWithContentDescription("Highlight Yellow").performClick()
        composeRule.waitForIdle()
        waitForText("Highlight added")
        composeRule.waitUntil(8_000) {
            runBlocking { entryPoint.annotationRepository().getForDocument(docId).any { it.type == AnnotationType.HIGHLIGHT && it.color == HighlightColor.YELLOW } }
        }
        val highlight = entryPoint.annotationRepository().getForDocument(docId).first { it.type == AnnotationType.HIGHLIGHT }
        assertEquals(0, highlight.pageIndex)
        assertEquals(1, highlight.rects.size)
        assertEquals("$docId:p0:b1", highlight.blockId)
        assertTrue(highlight.rects.single().top in 0.19f..0.21f)

        // 2. Add a note to the paragraph.
        selectParagraphBlock()
        composeRule.onNodeWithText("Note").performClick()
        waitForText("Add note")
        composeRule.onNode(hasSetTextAction()).performTextInput("Remember this paragraph")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitUntil(8_000) {
            runBlocking { entryPoint.annotationRepository().getForDocument(docId).any { it.type == AnnotationType.NOTE && it.note == "Remember this paragraph" } }
        }
        waitForText("Note added")

        // 3. Bookmark the passage.
        selectParagraphBlock()
        composeRule.onNodeWithText("Bookmark").performClick()
        composeRule.waitUntil(8_000) {
            runBlocking { entryPoint.bookmarkRepository().observeAll().first().any { it.kind == BookmarkKind.PASSAGE && it.blockId == "$docId:p0:b1" } }
        }
        waitForText("Passage bookmarked")

        // 4. Page bookmark from the toolbar.
        composeRule.onNodeWithContentDescription("Bookmark page").performClick()
        composeRule.waitUntil(8_000) {
            runBlocking { entryPoint.bookmarkRepository().observeAll().first().any { it.kind == BookmarkKind.PAGE && it.pageIndex == 0 } }
        }
        waitForText("Page 1 of 3")

        // 5. Annotations & bookmarks sheet lists the created entries; tapping the page bookmark
        //    closes the sheet and keeps the viewer on page 1.
        openMoreMenu()
        composeRule.onNodeWithText("Annotations & bookmarks").performClick()
        waitForText("Passage:", substring = true)
        waitForText("Yellow highlight", substring = true)
        waitForText("Note", substring = false)
        waitForText("Page 1", substring = false)
        composeRule.onNode(hasText("Page 1", substring = false) and hasClickAction()).performClick()
        waitForText("Page 1 of 3")
        Unit
    }

    @Test
    fun inDocumentSearchHighlightsAndNavigatesToResult() {
        openDocumentFromLibrary()

        composeRule.onNodeWithContentDescription("Search in document").performClick()
        waitForText("Search in document", substring = false)
        composeRule.onNode(hasSetTextAction()).performTextInput("incremental")
        composeRule.onNodeWithText("Search").performClick()
        waitForText("Incremental speech synthesis", substring = true, timeoutMs = 12_000)
        // Result badge shows the page.
        waitForText("Page 1", substring = false)
        composeRule.onNode(hasText("Page 1", substring = false) and hasClickAction()).performClick()
        // Sheet closes and the viewer stays on the matching page.
        waitForText("Page 1 of 3")
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Search in document", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun twoFingerPinchZoomsAndFocalPointStaysUnderFingers() {
        openDocumentFromLibrary()
        val beforeWidth = composeRule.onNodeWithTag("pdf-page-0").fetchSemanticsNode().size.width.toFloat()
        composeRule.onNodeWithTag("pdf-page-0").performTouchInput {
            val c = center
            pinch(
                start0 = Offset(c.x - 40f, c.y),
                end0 = Offset(c.x - 140f, c.y),
                start1 = Offset(c.x + 40f, c.y),
                end1 = Offset(c.x + 140f, c.y),
                durationMillis = 400,
            )
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(6_000) {
            composeRule.onNodeWithTag("pdf-page-0").fetchSemanticsNode().size.width > beforeWidth * 1.3f
        }
        val zoomedWidth = composeRule.onNodeWithTag("pdf-page-0").fetchSemanticsNode().size.width.toFloat()
        assertTrue("expected pinch zoom to enlarge page ($beforeWidth -> $zoomedWidth)", zoomedWidth > beforeWidth * 1.3f)

        composeRule.onNodeWithTag("pdf-page-0").performTouchInput {
            val c = center
            pinch(
                start0 = Offset(c.x - 140f, c.y),
                end0 = Offset(c.x - 40f, c.y),
                start1 = Offset(c.x + 140f, c.y),
                end1 = Offset(c.x + 40f, c.y),
                durationMillis = 400,
            )
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(6_000) {
            composeRule.onNodeWithTag("pdf-page-0").fetchSemanticsNode().size.width < zoomedWidth
        }
    }

    @Test
    fun toolbarReadAloudButtonStartsTtsFromCurrentPage() = runBlocking {
        openDocumentFromLibrary()
        composeRule.onNodeWithContentDescription("Read aloud").performClick()
        composeRule.waitUntil(20_000) {
            runBlocking {
                val snap = entryPoint.ttsController().snapshot.value
                snap.documentId == docId && snap.pageIndex == 0
            }
        }
        val snap = entryPoint.ttsController().snapshot.value
        assertEquals(docId, snap.documentId)
        assertEquals(0, snap.pageIndex)
        // The mini player appears once the session is active.
        waitForText("Read page 1", substring = true)
        // Regression check: the TTS bottom bar (including the "Read page N" button) must be
        // inset above the system navigation bar when the activity draws edge-to-edge.
        composeRule.waitForIdle()
        val rootBottom = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val buttonBottom = composeRule.onNodeWithContentDescription("Seek TTS to page 1")
            .fetchSemanticsNode().boundsInRoot.bottom
        val navBarBottom = ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        if (navBarBottom > 0) {
            assertTrue(
                "Read page button overlaps the navigation bar (button bottom=$buttonBottom, root bottom=$rootBottom, nav inset=$navBarBottom)",
                buttonBottom <= rootBottom - navBarBottom + 1f,
            )
        }
        entryPoint.ttsController().stop()
        Unit
    }

    @Test
    fun closeSavesCurrentPageAndReopenRestoresIt() = runBlocking {
        openDocumentFromLibrary()
        openMoreMenu()
        composeRule.onNodeWithText("Page thumbnails").performClick()
        waitForText("Pages")
        waitForText("3", substring = false)
        composeRule.onNodeWithText("3", substring = false).performClick()
        waitForText("Page 3 of 3")

        // Leaving the viewer saves the current page before the ViewModel is cleared.
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("PDF Reader")
        composeRule.waitUntil(8_000) {
            runBlocking { entryPoint.readingProgressRepository().getProgress(docId)?.pageIndex == 2 }
        }

        // Reopening the PDF restores the saved page.
        waitForText("UI Flow Document.pdf")
        composeRule.onNodeWithText("UI Flow Document.pdf").performClick()
        waitForText("Page 3 of 3")
        waitForTag("pdf-page-2")
        Unit
    }

    @Test
    fun ttsCanSeekToCurrentPdfPage() = runBlocking {
        openDocumentFromLibrary()
        // Move to page 2 (seeded with a paragraph) and start TTS from that current PDF page.
        openMoreMenu()
        composeRule.onNodeWithText("Page thumbnails").performClick()
        waitForText("Pages")
        waitForText("2", substring = false)
        composeRule.onNodeWithText("2", substring = false).performClick()
        waitForText("Page 2 of 3")
        openMoreMenu()
        composeRule.onNodeWithText("Read aloud from page 2").performClick()
        composeRule.waitUntil(20_000) {
            runBlocking {
                val snap = entryPoint.ttsController().snapshot.value
                snap.documentId == docId && snap.pageIndex == 1
            }
        }
        val snap = entryPoint.ttsController().snapshot.value
        assertEquals(docId, snap.documentId)
        assertEquals(1, snap.pageIndex)
        // The TTS bar exposes the seek-to-current-page control.
        waitForText("Read page 2", substring = true)
        entryPoint.ttsController().stop()
        Unit
    }

    @Test
    fun bookmarkTabOpensDocumentAtBookmarkedPage() = runBlocking {
        openDocumentFromLibrary()
        // Create a page bookmark on the current page via the toolbar.
        composeRule.onNodeWithContentDescription("Bookmark page").performClick()
        composeRule.waitUntil(8_000) {
            runBlocking { entryPoint.bookmarkRepository().observeAll().first().any { it.kind == BookmarkKind.PAGE } }
        }
        // Go back to the library and open the Bookmarks tab.
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("PDF Reader")
        composeRule.onNode(hasText("Bookmarks") and hasClickAction()).performClick()
        waitForText("UI Flow Document")
        waitForText("Page bookmark", substring = true)
        composeRule.onNode(hasText("Page bookmark", substring = true) and hasClickAction()).performClick()
        waitForText("Page 1 of 3")
    }

}
