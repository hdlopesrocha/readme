package com.pdfreader.feature.tts.text

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.ChunkKind
import com.pdfreader.core.common.model.SentenceSpan
import com.pdfreader.core.common.model.SourceSpan
import com.pdfreader.core.common.model.SpeechChunk
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.port.isSpeakable

/** A text block paired with the speech language resolved for it. */
data class ChunkSourceBlock(val block: TextBlock, val language: SpeechLanguage)

/**
 * Semantic chunking for incremental speech.
 *
 * - paragraphs are the primary unit, sentences the secondary unit;
 * - headings/titles are always separate chunks;
 * - long paragraphs are split strictly at sentence boundaries; sentences are never cut
 *   mid-phrase. A single long sentence is kept whole up to [HARD_MAX_CHUNK_CHARS] (below the
 *   Android TextToSpeech input limit); only a sentence longer than that is divided at clause
 *   punctuation (`, ; : — –`), with a word-boundary fallback reserved for an unpunctuated
 *   clause larger than the engine can speak at once;
 * - consecutive short paragraphs of the same section and language are grouped up to
 *   [TARGET_CHARS];
 * - list items keep their reading order;
 * - every chunk keeps an exact character-level map from speechText to displayText and to
 *   the original blocks (block id, offsets, page, bounds, sentence index).
 */
object TextChunker {
    /** Preferred upper bound for grouping whole sentences into one chunk. */
    const val MAX_CHUNK_CHARS = 400
    const val TARGET_CHARS = 300
    const val MIN_GROUP_CHARS = 80

    /**
     * A single sentence up to this length is emitted intact as one chunk so phrases and
     * prosody are never broken. This stays below Android TextToSpeech's 4000-character input
     * limit while covering virtually every real sentence.
     */
    const val HARD_MAX_CHUNK_CHARS = 3000

    /** Target piece size when an extreme sentence (> [HARD_MAX_CHUNK_CHARS]) is split at clauses. */
    private const val CLAUSE_PIECE_TARGET_CHARS = 900

    /** Last-resort size for splitting an unpunctuated clause that exceeds the engine limit. */
    private const val WORD_FALLBACK_PIECE_CHARS = 1800

    private const val CLAUSE_PUNCTUATION = ",;:—–"
    private const val CLOSING_PUNCTUATION = "\"”’')]}»"

    private data class Piece(val block: TextBlock, val start: Int, val end: Int, val language: SpeechLanguage)

    fun kindOf(type: BlockType): ChunkKind = when (type) {
        BlockType.TITLE -> ChunkKind.TITLE
        BlockType.HEADING -> ChunkKind.HEADING
        BlockType.LIST_ITEM -> ChunkKind.LIST_ITEM
        BlockType.TABLE -> ChunkKind.TABLE
        BlockType.FOOTNOTE -> ChunkKind.FOOTNOTE
        BlockType.PARAGRAPH -> ChunkKind.PARAGRAPH
        else -> ChunkKind.UNKNOWN
    }

    /** Chunks a page (or any ordered run of blocks) into speech chunks. */
    fun chunk(documentId: String, blocks: List<ChunkSourceBlock>, startOrdinal: Int = 0): List<SpeechChunk> {
        val result = ArrayList<SpeechChunk>()
        var ordinal = startOrdinal
        var group = ArrayList<Piece>()
        var groupKey: String? = null

        fun flushGroup() {
            if (group.isEmpty()) return
            result.add(buildChunk(documentId, group, ordinal++))
            group = ArrayList()
            groupKey = null
        }

        fun emit(pieces: List<Piece>) {
            for (piece in pieces) result.add(buildChunk(documentId, listOf(piece), ordinal++))
        }

        for (src in blocks) {
            val block = src.block
            if (!block.type.isSpeakable()) continue
            val trimmed = block.text.trim()
            if (trimmed.none { it.isLetterOrDigit() }) continue
            val lead = block.text.indexOf(trimmed)
            val end = lead + trimmed.length

            when (block.type) {
                BlockType.TITLE, BlockType.HEADING -> {
                    flushGroup()
                    emit(if (end - lead <= HARD_MAX_CHUNK_CHARS) listOf(Piece(block, lead, end, src.language)) else splitExtremeSentence(block, lead, end, src.language))
                }
                BlockType.LIST_ITEM -> {
                    flushGroup()
                    emit(splitLong(block, lead, end, src.language, MAX_CHUNK_CHARS))
                }
                else -> {
                    val isShortParagraph = block.type == BlockType.PARAGRAPH && trimmed.length <= MIN_GROUP_CHARS
                    if (isShortParagraph) {
                        val key = "${block.sectionId}|${src.language.tag}"
                        if (group.isNotEmpty() && groupKey != key) flushGroup()
                        val projected = group.sumOf { it.end - it.start } + trimmed.length + group.size
                        if (group.isNotEmpty() && projected > TARGET_CHARS) flushGroup()
                        if (group.isEmpty()) groupKey = key
                        group.add(Piece(block, lead, end, src.language))
                    } else {
                        flushGroup()
                        if (trimmed.length <= MAX_CHUNK_CHARS) {
                            emit(listOf(Piece(block, lead, end, src.language)))
                        } else {
                            emit(splitLong(block, lead, end, src.language, MAX_CHUNK_CHARS))
                        }
                    }
                }
            }
        }
        flushGroup()
        return result
    }

    private fun splitLong(block: TextBlock, start: Int, end: Int, language: SpeechLanguage, maxChars: Int): List<Piece> {
        val text = block.text.substring(start, end)
        val sentences = SentenceSplitter.split(text)
        if (sentences.isEmpty()) return listOf(Piece(block, start, end, language))
        val out = ArrayList<Piece>()
        var curStart = -1
        var curEnd = -1
        fun flush() {
            if (curStart >= 0) {
                out.add(Piece(block, start + curStart, start + curEnd, language))
                curStart = -1
                curEnd = -1
            }
        }
        for (r in sentences) {
            val len = r.last - r.first + 1
            if (len > HARD_MAX_CHUNK_CHARS) {
                flush()
                out.addAll(splitExtremeSentence(block, start + r.first, start + r.last + 1, language))
                continue
            }
            if (curStart < 0) {
                curStart = r.first
                curEnd = r.last + 1
            } else if (r.last + 1 - curStart <= maxChars) {
                curEnd = r.last + 1
            } else {
                flush()
                curStart = r.first
                curEnd = r.last + 1
            }
        }
        flush()
        if (out.isEmpty()) out.add(Piece(block, start, end, language))
        return out
    }

    /**
     * Splits an extremely long sentence (> [HARD_MAX_CHUNK_CHARS]) only at clause punctuation so
     * phrases stay together. If a single unpunctuated clause still exceeds the engine limit it
     * is the only case that falls back to whitespace word boundaries.
     */
    private fun splitExtremeSentence(block: TextBlock, start: Int, end: Int, language: SpeechLanguage): List<Piece> {
        val clauses = splitClauses(block.text, start, end)
        if (clauses.isEmpty()) return splitByWords(block, start, end, language, WORD_FALLBACK_PIECE_CHARS)
        val out = ArrayList<Piece>()
        var curStart = -1
        var curEnd = -1
        fun flush() {
            if (curStart >= 0) {
                out.add(Piece(block, curStart, curEnd, language))
                curStart = -1
                curEnd = -1
            }
        }
        for (r in clauses) {
            val len = r.last - r.first + 1
            if (len > HARD_MAX_CHUNK_CHARS) {
                flush()
                out.addAll(splitByWords(block, r.first, r.last + 1, language, WORD_FALLBACK_PIECE_CHARS))
                continue
            }
            if (curStart < 0) {
                curStart = r.first
                curEnd = r.last + 1
            } else if (r.last + 1 - curStart <= CLAUSE_PIECE_TARGET_CHARS) {
                curEnd = r.last + 1
            } else {
                flush()
                curStart = r.first
                curEnd = r.last + 1
            }
        }
        flush()
        if (out.isEmpty()) out.add(Piece(block, start, end, language))
        return out
    }

    /** Splits [start, end) at clause punctuation, returning trimmed absolute ranges in block.text. */
    private fun splitClauses(text: String, start: Int, end: Int): List<IntRange> {
        val out = ArrayList<IntRange>()
        var segStart = start
        var i = start
        while (i < end) {
            val ch = text[i]
            if (ch in CLAUSE_PUNCTUATION) {
                var j = i + 1
                while (j < end && text[j] in CLOSING_PUNCTUATION) j++
                if (j >= end || text[j].isWhitespace()) {
                    addTrimmedRange(out, text, segStart, j)
                    i = j
                    while (i < end && text[i].isWhitespace()) i++
                    segStart = i
                    continue
                }
            }
            i++
        }
        addTrimmedRange(out, text, segStart, end)
        return out
    }

    private fun addTrimmedRange(out: MutableList<IntRange>, text: String, start: Int, endExclusive: Int) {
        var a = start
        var b = endExclusive
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (b > a) out.add(a until b)
    }

    /**
     * Last-resort word-boundary split. Only used for an unpunctuated clause longer than the
     * TTS engine's maximum input size; normal sentences and even extreme sentences with clause
     * punctuation never reach this path.
     */
    private fun splitByWords(block: TextBlock, start: Int, end: Int, language: SpeechLanguage, maxChars: Int): List<Piece> {
        val text = block.text.substring(start, end)
        if (text.length <= maxChars) return listOf(Piece(block, start, end, language))
        val out = ArrayList<Piece>()
        var pieceStart = -1
        var pieceEnd = -1
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            val wordStart = i
            while (i < text.length && !text[i].isWhitespace()) i++
            val wordEnd = i
            if (pieceStart < 0) {
                pieceStart = wordStart
                pieceEnd = wordEnd
            } else if (wordEnd - pieceStart <= maxChars) {
                pieceEnd = wordEnd
            } else {
                out.add(Piece(block, start + pieceStart, start + pieceEnd, language))
                pieceStart = wordStart
                pieceEnd = wordEnd
            }
        }
        if (pieceStart >= 0) out.add(Piece(block, start + pieceStart, start + pieceEnd, language))
        return if (out.isEmpty()) listOf(Piece(block, start, end, language)) else out
    }

    private fun buildChunk(documentId: String, pieces: List<Piece>, ordinal: Int): SpeechChunk {
        val display = StringBuilder()
        val speech = StringBuilder()
        val speechToDisplay = ArrayList<Int>()
        val spans = ArrayList<SourceSpan>()
        val sentences = ArrayList<SentenceSpan>()
        val paragraphKey = pieces.first().block.id
        var sentenceIndex = 0

        for ((pieceIndex, piece) in pieces.withIndex()) {
            if (pieceIndex > 0) {
                display.append('\n')
                appendSpeechSpace(speech, speechToDisplay, display.length - 1)
            }
            val slice = piece.block.text.substring(piece.start, piece.end)
            val displayStart = display.length
            display.append(slice)
            val speechStartForSlice = speech.length

            for ((offset, ch) in slice.withIndex()) {
                val dIndex = displayStart + offset
                when {
                    ch.isWhitespace() || ch.code < 0x20 || ch == '\u00AD' -> appendSpeechSpace(speech, speechToDisplay, dIndex)
                    else -> {
                        speech.append(ch)
                        speechToDisplay.add(dIndex)
                    }
                }
            }

            val sliceSentences = SentenceSplitter.split(slice).ifEmpty { listOf(0 until slice.length) }
            val firstSentenceOfSpan = sentenceIndex
            for (r in sliceSentences) {
                val dStart = displayStart + r.first
                val dEnd = displayStart + r.last + 1
                val sStart = firstSpeechIndexAtOrAfter(speechToDisplay, dStart, speechStartForSlice, speech.length)
                val sEnd = firstSpeechIndexAtOrAfter(speechToDisplay, dEnd, sStart, speech.length)
                if (sEnd <= sStart) continue
                sentences.add(
                    SentenceSpan(
                        index = sentenceIndex,
                        displayStart = dStart,
                        displayEnd = dEnd,
                        speechStart = sStart,
                        speechEnd = sEnd,
                        blockId = piece.block.id,
                        bounds = piece.block.bounds,
                        pageIndex = piece.block.pageIndex,
                        blockStartOffset = piece.start + r.first,
                        blockEndOffset = piece.start + r.last + 1,
                    ),
                )
                sentenceIndex++
            }
            spans.add(
                SourceSpan(
                    blockId = piece.block.id,
                    pageIndex = piece.block.pageIndex,
                    startOffset = piece.start,
                    endOffset = piece.end,
                    bounds = piece.block.bounds,
                    sentenceIndex = firstSentenceOfSpan,
                    blockType = piece.block.type,
                    paragraphKey = paragraphKey,
                ),
            )
        }

        // Trim a trailing speech space.
        while (speech.isNotEmpty() && speech.last() == ' ') {
            speech.setLength(speech.length - 1)
            speechToDisplay.removeAt(speechToDisplay.size - 1)
        }
        // Clamp sentence speech ends to the trimmed speech text.
        val trimmedSentences = sentences.map { s ->
            val end = s.speechEnd.coerceAtMost(speech.length)
            val start = s.speechStart.coerceAtMost(end)
            s.copy(speechStart = start, speechEnd = end)
        }.filter { it.speechEnd > it.speechStart }

        val first = spans.first()
        val firstBlockId = first.blockId
        val firstOffset = first.startOffset
        return SpeechChunk(
            id = "$documentId:$firstBlockId:$firstOffset",
            documentId = documentId,
            ordinal = ordinal,
            pageIndex = pieces.first().block.pageIndex,
            sectionId = pieces.first().block.sectionId,
            displayText = display.toString(),
            speechText = speech.toString(),
            language = pieces.first().language,
            kind = kindOf(pieces.first().block.type),
            paragraphKey = paragraphKey,
            spans = spans,
            sentences = trimmedSentences,
            speechToDisplay = speechToDisplay,
        )
    }

    private fun appendSpeechSpace(speech: StringBuilder, map: MutableList<Int>, displayIndex: Int) {
        if (speech.isNotEmpty() && speech.last() != ' ') {
            speech.append(' ')
            map.add(displayIndex)
        }
    }

    private fun firstSpeechIndexAtOrAfter(map: List<Int>, displayIndex: Int, from: Int, toExclusive: Int): Int {
        var lo = from.coerceIn(0, map.size)
        var hi = toExclusive.coerceAtMost(map.size)
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (map[mid] < displayIndex) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
