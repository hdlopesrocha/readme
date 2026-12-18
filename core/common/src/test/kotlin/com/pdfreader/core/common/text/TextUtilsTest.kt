package com.pdfreader.core.common.text

import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.RectCodec
import com.pdfreader.core.common.model.SnippetSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.pdfreader.core.common.text.SearchQueryBuilder
import com.pdfreader.core.common.text.SearchSnippetBuilder

class TextUtilsTest {

    @Test
    fun `normalizeSearchText lowercases strips diacritics and collapses whitespace`() {
        assertEquals("capitulo 1 introducao ao texto", TextNormalizer.normalizeSearchText("  Capítulo  1\nIntrodução   ao TEXTO "))
        assertEquals("seccao 2 1", TextNormalizer.normalizeSearchText("Secção 2.1").replace(".", " "))
        assertEquals("acao", TextNormalizer.normalizeSearchText("AÇÃO"))
    }

    @Test
    fun `collapseWhitespace joins wrapped lines`() {
        assertEquals("hello world again", TextNormalizer.collapseWhitespace("hello\n  world\tagain"))
    }

    @Test
    fun `sanitizeControlChars replaces whitespace and drops control characters`() {
        assertEquals("a b c", TextNormalizer.sanitizeControlChars("a\nb\tc\u0000\u0007"))
    }

    @Test
    fun `normalizeForMatch ignores punctuation and case`() {
        assertEquals("capitulo 1 origem", TextNormalizer.normalizeForMatch("Capítulo 1: Origem!"))
    }

    @Test
    fun `snippet parser produces highlighted and plain segments`() {
        val segments = SnippetParser.parse("A <b>PDF</b> reader with <b>search</b>.")
        assertEquals(
            listOf(
                SnippetSegment("A ", false),
                SnippetSegment("PDF", true),
                SnippetSegment(" reader with ", false),
                SnippetSegment("search", true),
                SnippetSegment(".", false),
            ),
            segments,
        )
    }

    @Test
    fun `snippet parser tolerates unbalanced markers`() {
        val segments = SnippetParser.parse("open <b>never closed")
        assertEquals(listOf(SnippetSegment("open ", false), SnippetSegment("never closed", true)), segments)
        assertEquals(emptyList<SnippetSegment>(), SnippetParser.parse(""))
    }

    @Test
    fun `rect codec round trips`() {
        val rects = listOf(PageRect(0.1f, 0.2f, 0.3f, 0.4f), PageRect(0f, 0f, 1f, 1f))
        val encoded = RectCodec.encode(rects)
        assertEquals(rects, RectCodec.decode(encoded))
        assertEquals(emptyList<PageRect>(), RectCodec.decode(""))
    }

    @Test
    fun `page rect geometry helpers`() {
        val a = PageRect(0.1f, 0.1f, 0.4f, 0.4f)
        val b = PageRect(0.3f, 0.3f, 0.6f, 0.6f)
        val c = PageRect(0.7f, 0.7f, 0.9f, 0.9f)
        assertTrue(a.intersects(b))
        assertFalse(a.intersects(c))
        assertEquals(PageRect(0.1f, 0.1f, 0.6f, 0.6f), a.union(b))
        assertTrue(a.contains(0.2f, 0.2f))
        assertEquals(PageRect(0f, 0f, 1f, 1f), PageRect(-1f, -1f, 2f, 2f).clamp01())
        assertEquals(PageRect(0.25f, 0.5f, 0.5f, 0.75f), PageRect.fromPixels(100f, 200f, 200f, 300f, 400f, 400f))
    }

    @Test
    fun `search query builder parses normal and phrase modes safely`() {
        val normal = SearchQueryBuilder.parse("  Capítulo   introdução  ")!!
        assertEquals(listOf("capitulo", "introducao"), normal.terms)
        assertEquals("capitulo AND introducao*", normal.ftsMatch)
        assertEquals(false, normal.phraseMode)
        assertEquals(listOf("%capitulo%", "%introducao%"), normal.likePatterns)

        val phrase = SearchQueryBuilder.parse("\"European Portuguese voices\"")!!
        assertTrue(phrase.phraseMode)
        assertEquals("\"european portuguese voices\"", phrase.ftsMatch)
        assertEquals(listOf("%european portuguese voices%"), phrase.likePatterns)

        val forcedPhrase = SearchQueryBuilder.parse("two words", phraseModeRequested = true)!!
        assertEquals("\"two words\"", forcedPhrase.ftsMatch)

        // FTS syntax characters and operators cannot leak into the query.
        val injected = SearchQueryBuilder.parse("foo\" OR NEAR(bar) * : ^ - baz")!!
        assertEquals(listOf("foo", "or", "near", "bar", "baz"), injected.terms)
        assertEquals("foo AND or AND near AND bar AND baz*", injected.ftsMatch)
        assertNull(SearchQueryBuilder.parse("   "))
        assertNull(SearchQueryBuilder.parse("***"))
    }

    @Test
    fun `snippet builder highlights case and accent insensitive matches with original casing`() {
        val text = "O Capítulo 1 apresenta a introdução ao processamento incremental de texto."
        val snippet = SearchSnippetBuilder.build(text, listOf("capitulo", "introducao"), maxLength = 120)
        assertTrue("snippet=<$snippet>", snippet.contains("<b>Capítulo</b>"))
        assertTrue("snippet=<$snippet>", snippet.contains("<b>introdução</b>"))
        assertFalse(snippet.contains("Capitulo"))
        val noMatch = SearchSnippetBuilder.build(text, listOf("zzz"), maxLength = 30)
        assertTrue(noMatch.endsWith("…"))
        assertFalse(noMatch.contains("<b>"))
        val prefix = SearchSnippetBuilder.build("Incremental synthesis starts now", listOf("increm"))
        assertTrue("prefix=<$prefix>", prefix.contains("<b>Incremental</b>"))
    }
}
