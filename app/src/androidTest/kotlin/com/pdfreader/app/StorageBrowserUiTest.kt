package com.pdfreader.app

import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.pdfreader.app.di.InstrumentedTestEntryPoint
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.filesystem.SafFileSystem
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * End-to-end "Browse storage" flow: grants All files access via appops, creates a PDF inside an
 * existing folder on primary shared storage, navigates Library -> Browse storage -> volume ->
 * Download -> existing folder -> PDF and verifies the viewer opens it and the document is
 * persisted with the FILESYSTEM source. Cleans up the document, probe files and appop.
 */
@RunWith(AndroidJUnit4::class)
class StorageBrowserUiTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var context: Context
    private lateinit var entryPoint: InstrumentedTestEntryPoint
    private lateinit var saf: SafFileSystem
    private var probeDir: File? = null
    private var sourcePdf: File? = null
    private var docId: String? = null
    private var folderTreeUri: String? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        entryPoint = EntryPointAccessors.fromApplication(context.applicationContext, InstrumentedTestEntryPoint::class.java)
        saf = SafFileSystem(context)
    }

    @After
    fun cleanUp() {
        runBlocking {
            docId?.let { id -> runCatching { entryPoint.documentRepository().deleteDocuments(listOf(id)) } }
            folderTreeUri?.let { uri ->
                entryPoint.folderGrantRepository().getFolders()
                    .filter { it.treeUri == uri }
                    .forEach { grant -> runCatching { entryPoint.folderGrantRepository().removeFolder(grant.id) } }
            }
        }
        probeDir?.deleteRecursively()
        sourcePdf?.delete()
    }

    private fun waitForText(text: String, substring: Boolean = true, timeoutMs: Long = 15_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun targetVolume(): SafFileSystem.StorageVolumeInfo? {
        val volumes = saf.storageVolumes()
        return volumes.firstOrNull { it.removable } ?: volumes.firstOrNull { it.primary }
    }

    @Test
    fun browseExistingStorageFolderAndOpenPdf() = runBlocking<Unit> {
        assumeTrue(
            "All files access not granted; run: adb shell appops set com.pdfreader.app MANAGE_EXTERNAL_STORAGE allow",
            saf.hasAllFilesAccess(),
        )
        val volume = targetVolume()
        assumeTrue("No storage volume available", volume != null)
        val stamp = System.nanoTime()
        val dir = File(volume!!.path, "PdfReaderProbe-$stamp")
        val source = createTestPdf(context, "storage-ui-source-$stamp.pdf", pages = 2, linesPerPage = 3)
        val pdf = File(dir, "existing-folder-book.pdf")
        assertTrue("could not create probe folder", dir.mkdirs() || dir.isDirectory)
        source.copyTo(pdf, overwrite = true)
        probeDir = dir
        sourcePdf = source
        docId = SafFileSystem.documentIdForUri(Uri.fromFile(pdf).toString())

        waitForText("PDF Reader")
        composeRule.onNodeWithText("Browse storage").performClick()
        waitForText("Storage volumes")
        waitForText(volume.path)
        composeRule.onNodeWithText(volume.path).performClick()
        waitForText(dir.name)
        composeRule.onNodeWithText(dir.name).performClick()
        waitForText("existing-folder-book.pdf")
        composeRule.onNodeWithText("existing-folder-book.pdf").performClick()

        waitForText("Page 1 of 2")
        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithTag("pdf-page-0").fetchSemanticsNodes().isNotEmpty()
        }
        val stored = entryPoint.documentRepository().getDocument(docId!!)
        assertEquals("existing-folder-book.pdf", stored?.displayName)
        assertEquals(DocumentSource.FILESYSTEM, stored?.source)
        assertTrue("document should be accessible", stored?.accessible == true)
    }

    @Test
    fun addExistingStorageFolderToLibraryAndScanIt() = runBlocking<Unit> {
        assumeTrue(
            "All files access not granted; run: adb shell appops set com.pdfreader.app MANAGE_EXTERNAL_STORAGE allow",
            saf.hasAllFilesAccess(),
        )
        val volume = targetVolume()
        assumeTrue("No storage volume available", volume != null)
        val stamp = System.nanoTime()
        val dir = File(volume!!.path, "PdfReaderAddProbe-$stamp")
        val source = createTestPdf(context, "storage-add-source-$stamp.pdf", pages = 1, linesPerPage = 2)
        val pdf = File(dir, "existing-folder-book.pdf")
        assertTrue("could not create probe folder", dir.mkdirs() || dir.isDirectory)
        source.copyTo(pdf, overwrite = true)
        probeDir = dir
        sourcePdf = source
        val treeUri = Uri.fromFile(dir).toString()
        folderTreeUri = treeUri

        waitForText("PDF Reader")
        composeRule.onNodeWithText("Browse storage").performClick()
        waitForText("Storage volumes")
        waitForText(volume.path)
        composeRule.onNodeWithText(volume.path).performClick()
        waitForText(dir.name)
        composeRule.onNodeWithText(dir.name).performClick()
        waitForText("existing-folder-book.pdf")
        composeRule.onNodeWithContentDescription("Add this folder to the library").performClick()
        waitForText("Added ${dir.name}", timeoutMs = 20_000)

        val grant = entryPoint.folderGrantRepository().getFolders().firstOrNull { it.treeUri == treeUri }
        assertTrue("folder grant should exist for $treeUri", grant != null)
        val docs = entryPoint.documentRepository().getDocumentsInFolder(grant!!.id)
        assertEquals(1, docs.size)
        assertEquals("existing-folder-book.pdf", docs.single().displayName)
        assertEquals("existing-folder-book.pdf", docs.single().relativePath)
        assertEquals(DocumentSource.FILESYSTEM, docs.single().source)
        assertTrue(docs.single().accessible)
    }
}
