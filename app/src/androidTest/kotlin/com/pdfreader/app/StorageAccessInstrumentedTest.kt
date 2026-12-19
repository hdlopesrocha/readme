package com.pdfreader.app

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.filesystem.SafFileSystem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Verifies direct filesystem browsing and scanning (the "Browse storage" path): file:// folder
 * grants, recursive PDF discovery, metadata/stream access, path-traversal rejection and
 * storage-volume enumeration with "All files access" granted via appops.
 */
@RunWith(AndroidJUnit4::class)
class StorageAccessInstrumentedTest {

    private lateinit var context: Context
    private lateinit var saf: SafFileSystem

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        saf = SafFileSystem(context)
    }

    @Test
    fun fileTreeListsPdfsAndScansRecursively() = runBlocking {
        val stamp = System.nanoTime()
        val root = File(context.cacheDir, "storage-file-test-$stamp")
        val outside = File(context.cacheDir, "storage-outside-$stamp")
        try {
            val books = File(root, "Books").apply { mkdirs() }
            val sub = File(books, "Sub").apply { mkdirs() }
            outside.mkdirs()
            val source = createTestPdf(context, "storage-source-$stamp.pdf", pages = 1, linesPerPage = 2)
            val aPdf = File(books, "a.pdf")
            val bPdf = File(sub, "b.PDF")
            source.copyTo(aPdf, overwrite = true)
            source.copyTo(bPdf, overwrite = true)
            File(books, "notes.txt").writeText("not a pdf")
            File(books, ".hidden.pdf").writeBytes(byteArrayOf(1, 2, 3))
            File(outside, "secret.pdf").writeBytes(byteArrayOf(1, 2, 3))

            val rootUri = Uri.fromFile(root)
            assertTrue(saf.hasPersistedPermission(rootUri.toString()))
            assertTrue(saf.isTreeAccessible(rootUri))
            assertEquals(root.name, saf.displayNameForTree(rootUri))
            saf.persistTreePermission(rootUri)
            saf.releaseTreePermission(rootUri.toString())

            val entries = saf.listChildren(rootUri, "Books")
            assertTrue("directories must be listed first", entries.first().isDirectory && entries.first().name == "Sub")
            val aEntry = entries.first { it.name == "a.pdf" }
            assertTrue(aEntry.isPdf)
            assertTrue(entries.first { it.name == "notes.txt" }.isPdf.not())
            assertFalse(entries.any { it.name == ".hidden.pdf" })
            assertTrue(saf.listChildren(rootUri, "../${outside.name}").isEmpty())
            assertTrue(saf.listChildren(rootUri, "Books/../../${outside.name}").isEmpty())

            val batches = ArrayList<List<com.pdfreader.core.common.model.DiscoveredPdf>>()
            val summary = saf.scanPdfs(rootUri, folderId = 9L) { batches.add(it) }
            assertFalse(summary.inaccessible)
            assertEquals(2, summary.discovered)
            val found = batches.flatten()
            assertEquals(setOf("Books/a.pdf", "Books/Sub/b.PDF"), found.map { it.relativePath }.toSet())
            assertTrue(found.all { it.source == DocumentSource.FILESYSTEM && it.folderId == 9L })
            assertTrue(found.all { it.uri.startsWith("file:") })

            val aUri = Uri.fromFile(aPdf).toString()
            val meta = saf.queryMeta(aUri)
            assertNotNull(meta)
            assertTrue(meta!!.exists)
            assertEquals("a.pdf", meta.displayName)
            assertEquals(aPdf.length(), meta.sizeBytes)
            assertTrue(saf.isAccessible(aUri))
            val firstBytes = ByteArray(4)
            saf.openDescriptor(aUri).use { descriptor ->
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    var total = 0
                    while (total < firstBytes.size) {
                        val read = input.read(firstBytes, total, firstBytes.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    assertEquals(4, total)
                }
            }
            assertEquals("%PDF", String(firstBytes))
            saf.openInputStream(aUri)?.use { input -> assertTrue(input.read() >= 0) }
            val fingerprint = saf.computeFingerprint(aUri, meta.sizeBytes, meta.lastModified)
            assertNotNull(fingerprint)
            assertEquals(32, fingerprint!!.length)

            val missing = Uri.fromFile(File(root, "missing")).toString()
            assertFalse(saf.hasPersistedPermission(missing))
            assertFalse(saf.isTreeAccessible(Uri.parse(missing)))
            val inaccessible = saf.scanPdfs(Uri.parse(missing), null) { }
            assertTrue(inaccessible.inaccessible)
            source.delete()
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
        Unit
    }

    @Test
    fun storageVolumesAndExistingFoldersAreBrowsableWithAllFilesAccess() = runBlocking {
        // Grant beforehand from the host so the instrumentation process itself is not restarted:
        //   adb shell appops set com.pdfreader.app MANAGE_EXTERNAL_STORAGE allow
        assumeTrue(
            "All files access not granted; run: adb shell appops set com.pdfreader.app MANAGE_EXTERNAL_STORAGE allow",
            saf.hasAllFilesAccess(),
        )
        val volumes = saf.storageVolumes()
        val primary = volumes.firstOrNull { it.primary }
        assertTrue("expected a primary storage volume in $volumes", primary != null)
        assertTrue(File(primary!!.path).isDirectory)
        assertEquals(primary.label, saf.displayNameForTree(Uri.fromFile(File(primary.path))))

        val stamp = System.nanoTime()
        val probe = File(primary.path, "Download/pdfreader-storage-probe-$stamp")
        val source = createTestPdf(context, "storage-probe-$stamp.pdf", pages = 1, linesPerPage = 2)
        try {
            assertTrue("could not create probe folder ${probe.absolutePath}", probe.mkdirs() || probe.isDirectory)
            val probePdf = File(probe, "probe.pdf")
            source.copyTo(probePdf, overwrite = true)
            File(probe, "ignore.txt").writeText("not a pdf")

            val listed = saf.listStorageDirectory(probe.absolutePath)
            val pdfEntry = listed.firstOrNull { it.name == "probe.pdf" }
            assertNotNull("probe.pdf should be listed in ${probe.absolutePath}: $listed", pdfEntry)
            assertTrue(pdfEntry!!.isPdf)
            assertFalse(pdfEntry.isDirectory)
            assertTrue(saf.listStorageDirectory(File(primary.path).absolutePath).any {
                it.isDirectory && it.name == probe.parentFile?.name
            })

            val batches = ArrayList<List<com.pdfreader.core.common.model.DiscoveredPdf>>()
            val summary = saf.scanPdfs(Uri.fromFile(probe), null) { batches.add(it) }
            assertFalse(summary.inaccessible)
            assertEquals(1, summary.discovered)
            assertEquals("probe.pdf", batches.flatten().single().relativePath)
            assertTrue(saf.hasPersistedPermission(Uri.fromFile(probe).toString()))
            assertTrue(saf.isAccessible(Uri.fromFile(probePdf).toString()))
        } finally {
            probe.deleteRecursively()
            source.delete()
        }

        // When a removable SD card is attached (e.g. emulator launched with -sdcard), the
        // volume list must include it and existing folders on it must be browsable/scanable.
        val removable = volumes.firstOrNull { it.removable && it.path != primary.path }
        if (removable != null) {
            assertTrue(removable.label.isNotBlank())
            assertTrue(File(removable.path).isDirectory)
            assertEquals(removable.label, saf.displayNameForTree(Uri.fromFile(File(removable.path))))
            val sdStamp = System.nanoTime()
            val sdProbe = File(removable.path, "ExistingBooks-$sdStamp")
            val sdSource = createTestPdf(context, "storage-sd-$sdStamp.pdf", pages = 1, linesPerPage = 2)
            try {
                assertTrue("could not create SD probe folder ${sdProbe.absolutePath}", sdProbe.mkdirs() || sdProbe.isDirectory)
                val sdPdf = File(sdProbe, "sd-book.pdf")
                sdSource.copyTo(sdPdf, overwrite = true)
                assertTrue(saf.listStorageDirectory(removable.path).any { it.isDirectory && it.name == sdProbe.name })
                val listed = saf.listStorageDirectory(sdProbe.absolutePath)
                assertTrue(listed.any { it.name == "sd-book.pdf" && it.isPdf })
                val sdBatches = ArrayList<List<com.pdfreader.core.common.model.DiscoveredPdf>>()
                val sdSummary = saf.scanPdfs(Uri.fromFile(sdProbe), null) { sdBatches.add(it) }
                assertFalse(sdSummary.inaccessible)
                assertEquals(1, sdSummary.discovered)
                assertEquals("sd-book.pdf", sdBatches.flatten().single().relativePath)
                assertTrue(saf.hasPersistedPermission(Uri.fromFile(sdProbe).toString()))
                assertTrue(saf.isAccessible(Uri.fromFile(sdPdf).toString()))
            } finally {
                sdProbe.deleteRecursively()
                sdSource.delete()
            }
        }
        Unit
    }
}
