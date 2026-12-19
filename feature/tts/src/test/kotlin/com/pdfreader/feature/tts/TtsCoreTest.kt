package com.pdfreader.feature.tts

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.ChunkKind
import com.pdfreader.core.common.model.DetectedLanguage
import com.pdfreader.core.common.model.ResolvedVoice
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.model.VoiceAvailability
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.text.TextNormalizer
import com.pdfreader.feature.tts.text.ChunkSourceBlock
import com.pdfreader.feature.tts.text.LanguageDetector
import com.pdfreader.feature.tts.text.LanguageResolver
import com.pdfreader.feature.tts.text.SentenceSplitter
import com.pdfreader.feature.tts.text.TextChunker
import com.pdfreader.core.common.voice.VoiceGenderClassifier
import com.pdfreader.core.common.voice.VoiceResolver
import com.pdfreader.feature.tts.voice.WavUtil
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TtsCoreTest {

    private fun sentences(text: String): List<String> = SentenceSplitter.split(text).map { text.substring(it.first, it.last + 1) }

    @Test
    fun `sentence splitter handles english and portuguese punctuation`() {
        assertEquals(listOf("Hello world.", "This is a test!", "Is it?", "Yes."), sentences("Hello world. This is a test! Is it? Yes."))
        assertEquals(
            listOf("O Sr. Manuel chegou.", "Trouxe p. ex. dois livros.", "Foi bom."),
            sentences("O Sr. Manuel chegou. Trouxe p. ex. dois livros. Foi bom."),
        )
        assertEquals(listOf("Dr. Silva arrived.", "He brought e.g. two books."), sentences("Dr. Silva arrived. He brought e.g. two books."))
        assertEquals(listOf("See Fig. 2 for details.", "Then read Sec. 3."), sentences("See Fig. 2 for details. Then read Sec. 3."))
        assertEquals(listOf("The U.S. Army arrived.", "It was impressive."), sentences("The U.S. Army arrived. It was impressive."))
    }

    @Test
    fun `sentence splitter does not split decimals, initials or list markers`() {
        assertEquals(listOf("The value is 3.14 today.", "Next sentence."), sentences("The value is 3.14 today. Next sentence."))
        assertEquals(listOf("J. K. Rowling wrote it.", "It was good."), sentences("J. K. Rowling wrote it. It was good."))
        assertEquals(listOf("1. First item.", "2. Second item."), sentences("1. First item. 2. Second item."))
        val whole = "A single sentence without terminator"
        assertEquals(listOf(whole), sentences(whole))
    }

    private fun block(id: String, text: String, type: BlockType = BlockType.PARAGRAPH, page: Int = 0, order: Int = 0, section: String? = "s1") =
        TextBlock(id = id, documentId = "doc", pageIndex = page, orderIndex = order, text = text, type = type, bounds = com.pdfreader.core.common.model.PageRect(0.1f, 0.1f, 0.9f, 0.2f), sectionId = section)

    private fun en(block: TextBlock) = ChunkSourceBlock(block, SpeechLanguage.EN_US)

    @Test
    fun `chunker keeps headings separate, groups short paragraphs and skips headers`() {
        val heading = block("h1", "Chapter 1", BlockType.HEADING)
        val short1 = block("p1", "A short first paragraph.", order = 1)
        val short2 = block("p2", "Another short paragraph follows here.", order = 2)
        val short3 = block("p3", "And a third one closes the group.", order = 3)
        val footer = block("f1", "Page 12", BlockType.FOOTER, order = 4)
        val chunks = TextChunker.chunk("doc", listOf(en(heading), en(short1), en(short2), en(short3), en(footer)))

        assertEquals(2, chunks.size)
        assertEquals(ChunkKind.HEADING, chunks[0].kind)
        assertEquals("Chapter 1", chunks[0].speechText)
        val grouped = chunks[1]
        assertEquals(ChunkKind.PARAGRAPH, grouped.kind)
        assertEquals(3, grouped.spans.size)
        assertEquals("p1", grouped.paragraphKey)
        assertEquals("A short first paragraph.\nAnother short paragraph follows here.\nAnd a third one closes the group.", grouped.displayText)
        assertEquals("A short first paragraph. Another short paragraph follows here. And a third one closes the group.", grouped.speechText)
        assertEquals(3, grouped.sentences.size)
        assertEquals(listOf("p1", "p2", "p3"), grouped.sentences.map { it.blockId })
        assertEquals("doc:p1:0", grouped.id)
    }

    private fun assertChunkInvariants(chunk: com.pdfreader.core.common.model.SpeechChunk) {
        assertEquals(chunk.speechText.length, chunk.speechToDisplay.size)
        var previous = -1
        for (i in chunk.speechToDisplay.indices) {
            val d = chunk.speechToDisplay[i]
            assertTrue("map must be monotonic", d >= previous)
            assertTrue(d in chunk.displayText.indices)
            assertEquals("speech char must equal mapped display char", chunk.speechText[i], chunk.displayText[d])
            assertFalse("speech text must not contain newlines", chunk.speechText[i] == '\n')
            previous = d
        }
        assertFalse(chunk.speechText.endsWith(" "))
        assertTrue(chunk.sentences.isNotEmpty())
        for (s in chunk.sentences) {
            assertTrue(s.speechStart < s.speechEnd && s.speechEnd <= chunk.speechText.length)
            assertTrue(s.displayStart < s.displayEnd && s.displayEnd <= chunk.displayText.length)
            val speechSlice = chunk.speechText.substring(s.speechStart, s.speechEnd).trim()
            val displaySlice = TextNormalizer.collapseWhitespace(chunk.displayText.substring(s.displayStart, s.displayEnd))
            assertEquals(displaySlice, speechSlice)
        }
        assertEquals(chunk.sentences.size, chunk.sentences.map { it.index }.distinct().size)
        chunk.speechRangeToDisplay(0, chunk.speechText.length).let { assertNotNull(it) }
    }

    @Test
    fun `long paragraphs are split at sentence boundaries without losing text`() {
        val sentence = "This is a reasonably long sentence used to build a paragraph that exceeds the chunk limit easily."
        val text = (1..7).joinToString(" ") { "$sentence Part $it." }
        val chunks = TextChunker.chunk("doc", listOf(en(block("p1", text))))
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.displayText.length <= TextChunker.MAX_CHUNK_CHARS })
        assertTrue(chunks.all { it.kind == ChunkKind.PARAGRAPH && it.paragraphKey == "p1" })
        assertEquals(text, chunks.joinToString(" ") { it.displayText })
        chunks.forEach { assertChunkInvariants(it) }
        assertEquals(0 until chunks.size, chunks.map { it.ordinal }.toList().let { it.first() until it.last() + 1 })
    }

    @Test
    fun `long sentence is kept whole and never split mid-phrase`() {
        val words = (1..80).joinToString(" ") { "word$it" } + "."
        assertTrue(words.length > TextChunker.MAX_CHUNK_CHARS)
        assertTrue(words.length <= TextChunker.HARD_MAX_CHUNK_CHARS)
        val chunks = TextChunker.chunk("doc", listOf(en(block("p1", words))))
        assertEquals(1, chunks.size)
        assertEquals(words, chunks[0].displayText)
        assertEquals(words, chunks[0].speechText)
        chunks.forEach { assertChunkInvariants(it) }
    }

    @Test
    fun `long paragraph splits only between whole sentences`() {
        val s1 = "First sentence " + (1..45).joinToString(" ") { "alpha$it" } + "."
        val s2 = "Second sentence " + (1..55).joinToString(" ") { "beta$it" } + "."
        val s3 = "Third sentence ends the paragraph."
        val text = "$s1 $s2 $s3"
        val chunks = TextChunker.chunk("doc", listOf(en(block("p1", text))))
        assertTrue(chunks.size >= 2)
        assertEquals(text, chunks.joinToString(" ") { it.displayText })
        val wholeSentences = setOf(s1, s2, s3)
        for (chunk in chunks) {
            val parts = chunk.displayText.split(Regex("(?<=\\.)\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            assertTrue("chunk must contain only complete sentences", parts.isNotEmpty())
            assertTrue("chunk boundary broke a sentence: ${chunk.displayText}", parts.all { it in wholeSentences })
        }
        chunks.forEach { assertChunkInvariants(it) }
    }

    @Test
    fun `extreme sentence splits only at clause boundaries`() {
        val clause = "This clause keeps several words together"
        val sentence = (1..70).joinToString(", ") { "$clause number $it" } + "."
        assertTrue(sentence.length > TextChunker.HARD_MAX_CHUNK_CHARS)
        val chunks = TextChunker.chunk("doc", listOf(en(block("p1", sentence))))
        assertTrue(chunks.size >= 2)
        assertEquals(sentence, chunks.joinToString(" ") { it.displayText })
        for (chunk in chunks) {
            val t = chunk.displayText.trim()
            assertTrue("piece must end at a clause or sentence boundary: ${t.takeLast(30)}", t.endsWith(",") || t.endsWith("."))
            assertTrue("piece must start at a clause start: ${t.take(30)}", t.startsWith(clause))
            assertTrue(chunk.displayText.length <= TextChunker.HARD_MAX_CHUNK_CHARS)
            assertChunkInvariants(chunk)
        }
    }

    @Test
    fun `invariants hold for mixed content and mapping converts speech ranges to display ranges`() {
        val blocks = listOf(
            en(block("h", "Introduction", BlockType.HEADING)),
            en(block("p", "First sentence here. Second sentence follows with more words to read aloud. Third one ends it.", order = 1)),
            ChunkSourceBlock(block("l", "• First list item with words.", BlockType.LIST_ITEM, order = 2), SpeechLanguage.PT_PT),
            en(block("f", "1 A footnote at the bottom of the page.", BlockType.FOOTNOTE, order = 3)),
        )
        val chunks = TextChunker.chunk("doc", blocks)
        assertEquals(listOf(ChunkKind.HEADING, ChunkKind.PARAGRAPH, ChunkKind.LIST_ITEM, ChunkKind.FOOTNOTE), chunks.map { it.kind })
        assertEquals(SpeechLanguage.PT_PT, chunks[2].language)
        chunks.forEach { assertChunkInvariants(it) }
        val chunk = chunks[1]
        val second = chunk.sentences[1]
        val range = chunk.speechRangeToDisplay(second.speechStart, second.speechEnd)
        assertNotNull(range)
        val highlighted = chunk.displayText.substring(range!!.first, range.last + 1)
        assertTrue(highlighted.contains("Second sentence"))
        assertEquals(second.index, chunk.sentenceAtSpeechOffset(second.speechStart)?.index)
    }

    @Test
    fun `language detector distinguishes portuguese and english and returns null for short text`() {
        assertEquals(DetectedLanguage.ENGLISH, LanguageDetector.detect("This section explains incremental speech synthesis. The reader should start playing as soon as the first chunk is ready."))
        assertEquals(DetectedLanguage.PORTUGUESE, LanguageDetector.detect("Este capítulo apresenta os conceitos fundamentais da leitura assistida. O utilizador pode ouvir o texto enquanto acompanha a página."))
        assertNull(LanguageDetector.detect("Chapter 1"))
        assertNull(LanguageDetector.detect("Olá"))
        assertNull(LanguageDetector.detect("The cat. O gato."))
    }

    @Test
    fun `section resolver detects language per section and falls back to previous language`() = runTest {
        val sections = mapOf(
            "pt" to listOf(block("a", "Este capítulo apresenta os conceitos fundamentais da leitura assistida com atenção.", section = "pt")),
            "en" to listOf(block("b", "This section explains incremental speech synthesis so the reader can follow along.", section = "en")),
        )
        var variant = SpeechLanguage.EN_GB
        val resolver = LanguageResolver(
            sectionTextLoader = { id -> sections[id].orEmpty() },
            englishVariant = { variant },
        )
        val ptHeading = block("h1", "Introdução", BlockType.HEADING, section = "pt")
        assertEquals(SpeechLanguage.PT_PT, resolver.resolve(ptHeading))
        val enHeading = block("h2", "Overview", BlockType.HEADING, section = "en")
        assertEquals(SpeechLanguage.EN_GB, resolver.resolve(enHeading))
        // A short heading without a resolvable section inherits the previous language.
        val orphan = block("h3", "Notes", BlockType.HEADING, section = null)
        assertEquals(SpeechLanguage.EN_GB, resolver.resolve(orphan, sectionId = null))
        variant = SpeechLanguage.EN_US
        val ptBody = block("p", "Este texto continua em português europeu com palavras suficientes para detetar a língua.", section = null)
        assertEquals(SpeechLanguage.PT_PT, resolver.resolve(ptBody, sectionId = null))
    }

    private fun voice(name: String, language: SpeechLanguage, gender: VoiceGender, quality: Int = 4, network: Boolean = false, latency: Int = 200) =
        TtsVoiceInfo(name, language.tag, language.language, language.region, gender, quality, latency, network)

    private val ptFemale = voice("pt-pt-x-ptf-local", SpeechLanguage.PT_PT, VoiceGender.FEMALE, 5)
    private val ptMale = voice("pt-pt-x-ptm-local", SpeechLanguage.PT_PT, VoiceGender.MALE, 4)
    private val ptBr = TtsVoiceInfo("pt-br-x-ptb-local", "pt-BR", "pt", "BR", VoiceGender.FEMALE, 5, 200, false)
    private val enUsFemale = voice("en-us-x-female-local", SpeechLanguage.EN_US, VoiceGender.FEMALE, 5)
    private val enUsMale = voice("en-us-x-male-local", SpeechLanguage.EN_US, VoiceGender.MALE, 4)
    private val enUsNetwork = voice("en-us-x-network-female", SpeechLanguage.EN_US, VoiceGender.FEMALE, 5, network = true)
    private val enGbFemale = voice("en-gb-x-female-local", SpeechLanguage.EN_GB, VoiceGender.FEMALE, 4)

    @Test
    fun `voice resolver never substitutes brazilian portuguese for european portuguese`() {
        val resolved = VoiceResolver.resolve(listOf(ptBr, ptFemale, ptMale), SpeechLanguage.PT_PT, null, VoiceGender.UNKNOWN)
        assertTrue(resolved.isAvailable)
        assertEquals(ptFemale.name, resolved.voice?.name)
        val onlyBrazilian = VoiceResolver.resolve(listOf(ptBr, enUsFemale), SpeechLanguage.PT_PT, null, VoiceGender.UNKNOWN)
        assertFalse(onlyBrazilian.isAvailable)
        assertEquals(VoiceAvailability.LANGUAGE_NOT_SUPPORTED, onlyBrazilian.availability)
        assertNull(onlyBrazilian.voice)
    }

    @Test
    fun `voice resolver respects gender preference and falls back to unlabelled voices only`() {
        val available = listOf(ptFemale, ptMale, enUsFemale, enUsMale, enUsNetwork, enGbFemale)
        assertEquals(ptMale.name, VoiceResolver.resolve(available, SpeechLanguage.PT_PT, null, VoiceGender.MALE).voice?.name)
        assertEquals(ptFemale.name, VoiceResolver.resolve(available, SpeechLanguage.PT_PT, null, VoiceGender.FEMALE).voice?.name)

        val unknownVoice = voice("pt-pt-x-ptu-local", SpeechLanguage.PT_PT, VoiceGender.UNKNOWN, 3)
        val unlabelled = listOf(unknownVoice, ptFemale)
        val maleFallback = VoiceResolver.resolve(unlabelled, SpeechLanguage.PT_PT, null, VoiceGender.MALE)
        assertEquals(unknownVoice.name, maleFallback.voice?.name)
        val onlyFemale = VoiceResolver.resolve(listOf(ptFemale), SpeechLanguage.PT_PT, null, VoiceGender.MALE)
        assertEquals(VoiceAvailability.NO_LOCAL_VOICE, onlyFemale.availability)
    }

    @Test
    fun `voice resolver does not cross regions, avoids network voices and reports missing selected voice`() {
        val available = listOf(ptFemale, enUsFemale, enUsMale, enUsNetwork, enGbFemale)
        // Only en-GB exists while en-US is requested: no silent substitution.
        val usMissing = VoiceResolver.resolve(listOf(enGbFemale), SpeechLanguage.EN_US, null, VoiceGender.UNKNOWN)
        assertEquals(VoiceAvailability.LANGUAGE_NOT_SUPPORTED, usMissing.availability)
        // Best US voice is local even when a higher quality network voice exists.
        assertEquals(enUsFemale.name, VoiceResolver.resolve(available, SpeechLanguage.EN_US, null, VoiceGender.UNKNOWN).voice?.name)
        // Network-only language is reported as unavailable for offline use.
        assertEquals(VoiceAvailability.NO_LOCAL_VOICE, VoiceResolver.resolve(listOf(enUsNetwork), SpeechLanguage.EN_US, null, VoiceGender.UNKNOWN).availability)
        // Selected voice preferred when present.
        assertEquals(enUsMale.name, VoiceResolver.resolve(available, SpeechLanguage.EN_US, enUsMale.name, VoiceGender.UNKNOWN).voice?.name)
        // Selected voice that disappeared is reported, not silently replaced.
        val missing = VoiceResolver.resolve(available, SpeechLanguage.EN_US, "en-us-removed-voice", VoiceGender.UNKNOWN)
        assertEquals(VoiceAvailability.SELECTED_VOICE_MISSING, missing.availability)
        assertNull(missing.voice)
    }

    @Test
    fun `gender classifier trusts only explicit tokens`() {
        assertEquals(VoiceGender.FEMALE, VoiceGenderClassifier.classify("en-us-x-iol-female-local", "en-US"))
        assertEquals(VoiceGender.MALE, VoiceGenderClassifier.classify("en-us-x-iom-male-local", "en-US"))
        assertEquals(VoiceGender.FEMALE, VoiceGenderClassifier.classify("pt-PT-feminina", "pt-PT"))
        assertEquals(VoiceGender.MALE, VoiceGenderClassifier.classify("pt-PT-masculino", "pt-PT"))
        assertEquals(VoiceGender.UNKNOWN, VoiceGenderClassifier.classify("pt-pt-x-ptc-local", "pt-PT"))
        assertEquals(VoiceGender.UNKNOWN, VoiceGenderClassifier.classify("en-us-x-tpf-local", "en-US"))
    }

    @Test
    fun `wav parser validates header and computes duration`() {
        fun header(byteRate: Int, sampleRate: Int = 16000, channels: Int = 1): ByteArray {
            val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray()).putInt(0).put("WAVE".toByteArray())
            buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
                .putInt(sampleRate).putInt(byteRate).putShort(2).putShort(16)
            buffer.put("data".toByteArray()).putInt(0)
            return buffer.array()
        }
        val info = WavUtil.parse(header(16000), 44L + 32000L)
        assertNotNull(info)
        assertEquals(2000L, info!!.durationMs)
        assertEquals(16000, info.byteRate)
        assertNull(WavUtil.parse(ByteArray(44), 1000L))
        assertNull(WavUtil.parse(header(16000), 44L))
        assertNotNull(WavUtil.parse(header(16000), 44L + 16000L))
    }
}
