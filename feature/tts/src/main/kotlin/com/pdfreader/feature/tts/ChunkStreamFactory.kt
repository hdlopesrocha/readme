package com.pdfreader.feature.tts

import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.SpeechChunk
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsAnchor
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.feature.tts.text.ChunkSourceBlock
import com.pdfreader.feature.tts.text.LanguageResolver
import com.pdfreader.feature.tts.text.TextChunker
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Cold, backpressured stream of speech chunks starting at a deterministic anchor. Pages are
 * loaded one at a time on demand (P1 for the anchor page, P2 afterwards), so the whole
 * document is never extracted before playback starts. Chunk production suspends while the
 * downstream synthesiser is blocked by the bounded audio buffer.
 */
class ChunkStreamFactory(
    private val textProvider: DocumentTextProvider,
    private val sectionBlocksLoader: suspend (documentId: String, sectionId: String) -> List<TextBlock>,
) {
    fun chunkFlow(
        documentId: String,
        anchor: TtsAnchor,
        englishVariant: suspend () -> SpeechLanguage,
        onPageLoaded: ((Int, Int) -> Unit)? = null,
    ): Flow<SpeechChunk> = flow {
        val pageCount = textProvider.pageCount(documentId)
        if (pageCount <= 0) return@flow
        val resolver = LanguageResolver(
            sectionTextLoader = { sectionId -> sectionBlocksLoader(documentId, sectionId) },
            englishVariant = englishVariant,
        )
        var page = anchor.pageIndex.coerceIn(0, pageCount - 1)
        val startPage = page
        var emitted = 0
        var anchorPassed = anchor.blockId == null

        while (page < pageCount) {
            currentCoroutineContext().ensureActive()
            val priority = if (page == startPage) Priority.P1 else Priority.P2
            val blocks = textProvider.ensurePageText(documentId, page, priority = priority, allowOcr = true)
            onPageLoaded?.invoke(page, pageCount)
            if (blocks.isNotEmpty()) {
                val sources = blocks.map { ChunkSourceBlock(it, resolver.resolve(it)) }
                val drafts = TextChunker.chunk(documentId, sources, startOrdinal = 0)
                if (!anchorPassed) {
                    val blockOrder = blocks.withIndex().associate { it.value.id to it.index }
                    val anchorIdx = anchor.blockId?.let { blockOrder[it] }
                    for (draft in drafts) {
                        val first = draft.spans.first()
                        val chunkIdx = blockOrder[first.blockId] ?: -1
                        val atOrAfter = anchorIdx == null || chunkIdx > anchorIdx ||
                            (chunkIdx == anchorIdx && first.startOffset >= anchor.textOffset) ||
                            draft.spans.any { it.blockId == anchor.blockId && it.startOffset <= anchor.textOffset && anchor.textOffset < it.endOffset }
                        if (!atOrAfter) continue
                        anchorPassed = true
                        emit(draft.copy(ordinal = emitted++))
                    }
                } else {
                    for (draft in drafts) emit(draft.copy(ordinal = emitted++))
                }
            }
            page++
        }
    }
}
