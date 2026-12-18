package com.pdfreader.app

import android.Manifest
import android.content.Context
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.port.TtsHighlight
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.core.common.text.SearchEntries
import com.pdfreader.core.filesystem.TtsAudioCache
import com.pdfreader.feature.tts.TtsController
import com.pdfreader.feature.tts.TtsPlaybackStatus
import com.pdfreader.feature.tts.TtsUiState
import com.pdfreader.app.di.InstrumentedTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * End-to-end test of the incremental TTS pipeline with the real engine and the real Media3
 * playback service: real Google TTS synthesis to WAV files, bounded chunk preparation, Media3
 * playlist consumption across several chunks, per-section language detection, sentence
 * highlight emission and reading-position persistence.
 */
@RunWith(AndroidJUnit4::class)
class TtsPipelineInstrumentedTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val documentId = "tts-e2e-document"
    private lateinit var context: Context
    private lateinit var entryPoint: InstrumentedTestEntryPoint
    private var scenario: ActivityScenario<MainActivity>? = null
    private var collectorScope: CoroutineScope? = null

    private suspend fun seedDocument() {
        val doc = Document(
            id = documentId,
            uri = "content://test/tts-e2e",
            displayName = "TTS pipeline test.pdf",
            sizeBytes = 1234,
            lastModified = 1,
            folderId = null,
            relativePath = "TTS pipeline test.pdf",
            pageCount = 1,
            addedAt = 1,
            lastOpenedAt = System.currentTimeMillis(),
            accessible = true,
        )
        entryPoint.documentRepository().upsertDocuments(listOf(doc))

        val page0 = listOf(
            TextBlock(
                "$documentId:p0:b0", documentId, 0, 0,
                "Este é o primeiro parágrafo em português europeu para o teste de leitura assistida.",
                BlockType.PARAGRAPH, PageRect(0.1f, 0.10f, 0.9f, 0.18f), sectionId = "pt",
            ),
            TextBlock(
                "$documentId:p0:b1", documentId, 0, 1,
                "O leitor pode ouvir o texto enquanto acompanha a página com atenção.",
                BlockType.PARAGRAPH, PageRect(0.1f, 0.20f, 0.9f, 0.28f), sectionId = "pt",
            ),
            TextBlock(
                "$documentId:p0:b2", documentId, 0, 2,
                "This is the first paragraph in English for the end to end speech synthesis test.",
                BlockType.PARAGRAPH, PageRect(0.1f, 0.30f, 0.9f, 0.38f), sectionId = "en",
            ),
            TextBlock(
                "$documentId:p0:b3", documentId, 0, 3,
                "The reader follows the story while text and audio stay synchronized.",
                BlockType.PARAGRAPH, PageRect(0.1f, 0.40f, 0.9f, 0.48f), sectionId = "en",
            ),
        )
        val content = entryPoint.documentContentRepository()
        content.replacePageText(
            PageRecord(
                documentId = documentId, pageIndex = 0, widthPoints = 595f, heightPoints = 842f, rotation = 0,
                hasTextLayer = true, charCount = 300, textExtractedAt = 1L,
            ),
            page0,
            SearchEntries.forBlocks(documentId, 0, page0),
        )
    }

    private suspend fun cleanup() {
        runCatching {
            val controller = entryPoint.ttsController()
            controller.stop()
        }
        runCatching { entryPoint.documentRepository().deleteDocuments(listOf(documentId)) }
        runCatching { entryPoint.ttsProgressRepository().clear(documentId) }
    }

    @After
    fun tearDown() = runBlocking {
        runCatching { collectorScope?.cancel() }
        runCatching { scenario?.close() }
        cleanup()
        runCatching { entryPoint.preferencesRepository().setAutoContinue(true) }
        runCatching { entryPoint.preferencesRepository().setTtsBackend(TtsBackendType.BUFFERED_MEDIA3) }
        Unit
    }

    @Test
    fun bufferedBackendSynthesisesAndPlaysMultipleChunksInTwoLanguages() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        entryPoint = EntryPointAccessors.fromApplication(context.applicationContext, InstrumentedTestEntryPoint::class.java)
        cleanup()
        seedDocument()

        // English variant en-GB so the test proves the detected English maps to the selected variant.
        entryPoint.preferencesRepository().setEnglishVariant(SpeechLanguage.EN_GB)
        entryPoint.preferencesRepository().setTtsBackend(TtsBackendType.BUFFERED_MEDIA3)
        entryPoint.preferencesRepository().setAutoContinue(false)
        entryPoint.preferencesRepository().setTtsSpeed(1.0f)
        entryPoint.preferencesRepository().setPreferredVoice(SpeechLanguage.PT_PT, null)
        entryPoint.preferencesRepository().setPreferredVoice(SpeechLanguage.EN_GB, null)

        // Audio focus is only granted to a foreground application; keep the UI resumed as in real use.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(400)

        val controller = entryPoint.ttsController()
        val states = CopyOnWriteArrayList<TtsUiState>()
        val highlights = CopyOnWriteArrayList<TtsHighlight>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        collectorScope = scope
        scope.launch { controller.state.collect { states.add(it) } }
        scope.launch { controller.highlight.collect { h -> if (h != null) highlights.add(h) } }
        scope.launch { controller.spokenRange.collect { } }

        controller.playFrom(documentId, null)
        val finished = withTimeoutOrNull(150_000) {
            controller.state.first { it.status == TtsPlaybackStatus.COMPLETED || it.status == TtsPlaybackStatus.ERROR }
        }
        if (finished == null) {
            val last = controller.state.value
            val timeline = states.map { "${it.status}:${it.currentChunk?.ordinal}:${it.language?.tag}" }.distinct()
            throw AssertionError("TTS session did not complete in time. Last state: $last. Timeline: $timeline; error log: ${com.pdfreader.core.common.metrics.PerformanceMetrics.snapshot()}")
        }
        Log.i("TtsPipelineTest", "Session finished: ${finished.status} error=${finished.error} chunksSpoken=${finished.chunksSpoken} firstAudioLatencyMs=${finished.firstAudioLatencyMs}")
        Log.i("TtsPipelineTest", "Status timeline: " + states.map { "${it.status}:${it.currentChunk?.ordinal ?: "-"}:${it.language?.tag ?: "-"}:${it.voiceName ?: "-"}" }.distinct())

        assertNull("Unexpected TTS error: ${finished.error}", finished.error)
        assertEquals(TtsPlaybackStatus.COMPLETED, finished.status)

        // Distinct chunks: the four paragraphs form four chunks (two Portuguese, two English/grouped).
        val seenChunkIds = states.mapNotNull { it.currentChunk?.id }.distinct()
        val seenOrdinals = states.mapNotNull { it.currentChunk?.ordinal }.distinct().sorted()
        assertTrue("expected at least 3 distinct chunks, saw $seenOrdinals ($seenChunkIds)", seenChunkIds.size >= 3)

        val languagesSeen = states.mapNotNull { it.language }.distinct()
        assertTrue("Portuguese chunk must be spoken as pt-PT, saw $languagesSeen", SpeechLanguage.PT_PT in languagesSeen)
        assertTrue("English chunk must use the selected en-GB variant, saw $languagesSeen", SpeechLanguage.EN_GB in languagesSeen)
        assertTrue("pt-BR must never be selected", states.none { it.language?.tag == "pt-BR" })
        assertTrue("voices must be reported for chunks", states.any { it.voiceName != null })

        // The chunker preserves document order: Portuguese chunks come before English ones.
        val firstLanguageByOrdinal = states.mapNotNull { s -> s.currentChunk?.let { it.ordinal to s.language?.tag } }.distinct().sortedBy { it.first }
        val firstPortuguese = firstLanguageByOrdinal.indexOfFirst { it.second == "pt-PT" }
        val firstEnglish = firstLanguageByOrdinal.indexOfFirst { it.second == "en-GB" }
        assertTrue("Portuguese section should be read before the English section: $firstLanguageByOrdinal", firstPortuguese >= 0 && firstEnglish > firstPortuguese)

        // Progress persisted for resume.
        val saved = entryPoint.ttsProgressRepository().get(documentId)
        assertNotNull("TTS progress should be persisted", saved)
        assertTrue(saved!!.snippet?.isNotBlank() == true)
        assertTrue(saved.blockId?.startsWith("$documentId:p0:") == true)

        // Synchronisation highlights: display ranges and PDF bounds present, buffered estimate flagged non-precise.
        assertTrue("expected highlight ranges, got ${highlights.size}", highlights.isNotEmpty())
        assertTrue(highlights.all { it.documentId == documentId && it.displayEnd > it.displayStart && it.bounds.isNotEmpty() })
        assertTrue("buffered backend must not claim precise word ranges", highlights.none { it.precise })
        assertTrue(highlights.any { it.pageIndex == 0 && it.sentenceIndex >= 0 })

        // Temporary audio of the session is removed when playback completes.
        val leftover = entryPoint.ttsAudioCache().totalBytes()
        Log.i("TtsPipelineTest", "TTS audio cache bytes after completion: $leftover")
        assertEquals(0L, leftover)

        // State cleanup: stop returns to IDLE and frees the foreground playback.
        controller.stop()
        assertTrue(controller.state.first { it.status == TtsPlaybackStatus.IDLE }.documentId == null)
        Unit
    }

    @Test
    fun streamingBackendSpeaksChunksDirectlyThroughTextToSpeech() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        entryPoint = EntryPointAccessors.fromApplication(context.applicationContext, InstrumentedTestEntryPoint::class.java)
        cleanup()
        seedDocument()
        entryPoint.preferencesRepository().setEnglishVariant(SpeechLanguage.EN_US)
        entryPoint.preferencesRepository().setTtsBackend(TtsBackendType.STREAMING_TTS)
        entryPoint.preferencesRepository().setAutoContinue(false)
        entryPoint.preferencesRepository().setTtsSpeed(1.0f)
        entryPoint.preferencesRepository().setPreferredVoice(SpeechLanguage.PT_PT, null)
        entryPoint.preferencesRepository().setPreferredVoice(SpeechLanguage.EN_US, null)

        scenario = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(400)

        val controller = entryPoint.ttsController()
        val states = CopyOnWriteArrayList<TtsUiState>()
        val highlights = CopyOnWriteArrayList<TtsHighlight>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        collectorScope = scope
        scope.launch { controller.state.collect { states.add(it) } }
        scope.launch { controller.highlight.collect { h -> if (h != null) highlights.add(h) } }

        controller.playFrom(documentId, null)
        val finished = withTimeoutOrNull(150_000) {
            controller.state.first { it.status == TtsPlaybackStatus.COMPLETED || it.status == TtsPlaybackStatus.ERROR }
        }
        if (finished == null) {
            val timeline = states.map { "${it.status}:${it.currentChunk?.ordinal}:${it.language?.tag}" }.distinct()
            throw AssertionError("Streaming TTS session did not complete. Last state: ${controller.state.value}. Timeline: $timeline")
        }
        Log.i("TtsPipelineTest", "Streaming session finished: ${finished.status} error=${finished.error} chunksSpoken=${finished.chunksSpoken} backend=${finished.backend}")
        Log.i("TtsPipelineTest", "Streaming timeline: " + states.map { "${it.status}:${it.currentChunk?.ordinal ?: "-"}:${it.language?.tag ?: "-"}:${it.voiceName ?: "-"}" }.distinct())
        Log.i("TtsPipelineTest", "Streaming highlights=${highlights.size} precise=${highlights.count { it.precise }}")

        assertNull("Unexpected streaming TTS error: ${finished.error}", finished.error)
        assertEquals(TtsPlaybackStatus.COMPLETED, finished.status)
        assertEquals(TtsBackendType.STREAMING_TTS, finished.backend)
        val seenChunks = states.mapNotNull { it.currentChunk?.id }.distinct()
        assertTrue("expected at least 2 chunks spoken via streaming, saw ${seenChunks.size}", seenChunks.size >= 2)
        val languages = states.mapNotNull { it.language }.distinct()
        assertTrue("pt-PT expected, saw $languages", SpeechLanguage.PT_PT in languages)
        assertTrue("en-US expected (selected variant), saw $languages", SpeechLanguage.EN_US in languages)
        assertNotNull("TTS progress should be persisted", entryPoint.ttsProgressRepository().get(documentId))
        assertTrue("highlights should be emitted", highlights.isNotEmpty())
        assertTrue("display ranges present", highlights.all { it.displayEnd > it.displayStart && it.bounds.isNotEmpty() && it.documentId == documentId })
        Unit
    }
}
