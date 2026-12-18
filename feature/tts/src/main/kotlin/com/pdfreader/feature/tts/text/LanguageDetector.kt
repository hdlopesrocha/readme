package com.pdfreader.feature.tts.text

import com.pdfreader.core.common.model.DetectedLanguage
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.port.isSpeakable
import java.util.Locale

/**
 * Lightweight Portuguese-vs-English detector based on function words and characteristic
 * characters. The output is a language, not a regional variant: Portuguese is always mapped
 * to European Portuguese (pt-PT), English to the variant selected in settings. Texts that
 * are too short or ambiguous return null so the caller can use its context (section or
 * previous chunk) instead of guessing.
 */
object LanguageDetector {

    private val PORTUGUESE_WORDS = setOf(
        "o", "os", "um", "uma", "uns", "umas", "de", "do", "da", "dos", "das", "em", "no", "na",
        "nos", "nas", "por", "pelo", "pela", "pelos", "pelas", "para", "com", "sem", "que", "não",
        "nao", "se", "ao", "aos", "à", "às", "é", "são", "sao", "ser", "está", "estão", "este",
        "esta", "estes", "estas", "este", "isso", "isto", "aquilo", "também", "tambem", "mais",
        "mas", "como", "quando", "onde", "entre", "sobre", "após", "apos", "durante", "cada",
        "muito", "muita", "muitos", "muitas", "pode", "podem", "deve", "devem", "utilizador",
        "utilizadores", "leitor", "leitores", "livro", "texto", "textos", "página", "pagina",
        "páginas", "capítulo", "capitulo", "secção", "seção", "seccao", "introdução", "introducao",
        "conteúdo", "conteudo", "exemplo", "forma", "parte", "primeiro", "primeira", "segundo",
        "segunda", "ainda", "já", "ja", "só", "so", "bem", "foi", "foram", "era", "eram", "ter",
        "tem", "têm", "tem", "fazer", "dizer", "ver", "dar", "saber", "quer", "porque", "embora",
        "então", "entao", "assim", "aqui", "ali", "depois", "antes", "agora", "sempre", "nunca",
    )

    private val ENGLISH_WORDS = setOf(
        "the", "and", "of", "to", "in", "on", "at", "for", "with", "from", "by", "is", "are",
        "was", "were", "be", "been", "being", "this", "that", "these", "those", "it", "its",
        "not", "but", "have", "has", "had", "will", "would", "can", "could", "should", "they",
        "their", "them", "there", "here", "which", "who", "whom", "what", "when", "where", "why",
        "how", "reader", "readers", "book", "text", "texts", "page", "pages", "chapter", "section",
        "introduction", "content", "example", "form", "part", "first", "second", "still", "already",
        "only", "well", "into", "over", "about", "more", "most", "such", "than", "then", "if",
        "does", "did", "doing", "because", "although", "though", "so", "out", "up", "down", "each",
        "every", "other", "another", "between", "during", "after", "before", "now", "always", "never",
    )

    private const val PORTUGUESE_SPECIFIC_CHARS = "ãõçêôâà"
    private const val MIN_LETTERS = 12

    fun detect(text: String): DetectedLanguage? {
        val letters = text.count { it.isLetter() }
        if (letters < MIN_LETTERS) return null
        val lower = text.lowercase(Locale.ROOT)
        var pt = 0f
        var en = 0f
        for (word in lower.split(Regex("[^\\p{L}]+"))) {
            if (word.isEmpty()) continue
            if (word in PORTUGUESE_WORDS) pt += 1f
            if (word in ENGLISH_WORDS) en += 1f
        }
        var specific = 0
        for (ch in lower) if (ch in PORTUGUESE_SPECIFIC_CHARS) specific++
        pt += minOf(specific, 12) * 0.5f
        val best = maxOf(pt, en)
        if (best <= 0f) return null
        val diff = kotlin.math.abs(pt - en)
        if (diff < maxOf(1f, best * 0.2f)) return null
        return if (pt > en) DetectedLanguage.PORTUGUESE else DetectedLanguage.ENGLISH
    }

    fun toSpeechLanguage(detected: DetectedLanguage, englishVariant: SpeechLanguage): SpeechLanguage =
        SpeechLanguage.forDetected(detected, englishVariant)
}

/**
 * Resolves the speech language for each block with section-level detection: the text of a
 * section (sampled from its first blocks) is detected once and cached; individual blocks and
 * the previously detected language are fallbacks for short or ambiguous sections.
 */
class LanguageResolver(
    private val sectionTextLoader: suspend (String) -> List<TextBlock>,
    private val englishVariant: suspend () -> SpeechLanguage,
    private val maxSectionBlocks: Int = 8,
    private val maxSectionChars: Int = 2000,
) {
    private val sectionCache = HashMap<String, DetectedLanguage?>()
    private var lastLanguage: SpeechLanguage? = null

    suspend fun resolve(block: TextBlock, sectionId: String? = block.sectionId): SpeechLanguage {
        val id = sectionId ?: block.sectionId
        if (id != null) {
            val detected = if (sectionCache.containsKey(id)) {
                sectionCache[id]
            } else {
                val sample = runCatching {
                    buildString {
                        sectionTextLoader(id).filter { it.type.isSpeakable() }.take(maxSectionBlocks).forEach { b ->
                            if (length < maxSectionChars) append(b.text).append(' ')
                        }
                    }.take(maxSectionChars)
                }.getOrDefault("")
                LanguageDetector.detect(sample).also { sectionCache[id] = it }
            }
            if (detected != null) {
                val language = LanguageDetector.toSpeechLanguage(detected, englishVariant())
                lastLanguage = language
                return language
            }
        }
        val own = LanguageDetector.detect(block.text)
        if (own != null) {
            val language = LanguageDetector.toSpeechLanguage(own, englishVariant())
            lastLanguage = language
            return language
        }
        return lastLanguage ?: LanguageDetector.toSpeechLanguage(DetectedLanguage.ENGLISH, englishVariant())
    }
}
