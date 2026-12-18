package com.pdfreader.feature.documentstructure.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingPatternsTest {

    @Test
    fun `english chapter and section patterns`() {
        HeadingPatterns.classify("Chapter 1").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.CHAPTER, it.keyword); assertEquals(2, it.levelHint)
        }
        HeadingPatterns.classify("CHAPTER 1.2: The Details").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.CHAPTER, it.keyword); assertEquals(3, it.levelHint)
        }
        HeadingPatterns.classify("Part II").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.PART, it.keyword); assertEquals(1, it.levelHint)
        }
        HeadingPatterns.classify("Section 2.3").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.SECTION, it.keyword); assertEquals(3, it.levelHint)
        }
    }

    @Test
    fun `portuguese chapter and section patterns`() {
        HeadingPatterns.classify("Capítulo 1").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.CHAPTER, it.keyword); assertEquals(2, it.levelHint)
        }
        HeadingPatterns.classify("CAPÍTULO 3 — Conclusões").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.CHAPTER, it.keyword)
        }
        HeadingPatterns.classify("Secção 2.1").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.SECTION, it.keyword); assertEquals(3, it.levelHint)
        }
        HeadingPatterns.classify("Seção 2.1.4").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.SECTION, it.keyword); assertEquals(4, it.levelHint)
        }
        HeadingPatterns.classify("Parte 2").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.PART, it.keyword)
        }
    }

    @Test
    fun `decimal numbering and appendices`() {
        HeadingPatterns.classify("1 Introduction").let {
            assertTrue(it.matched); assertEquals(2, it.levelHint); assertEquals("1", it.number)
        }
        HeadingPatterns.classify("2.3.1 Implementation Details").let {
            assertTrue(it.matched); assertEquals(4, it.levelHint); assertEquals("2.3.1", it.number); assertEquals(3, it.numberingDepth)
        }
        HeadingPatterns.classify("Appendix A").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.APPENDIX, it.keyword); assertEquals(1, it.levelHint)
        }
        HeadingPatterns.classify("Anexo B").let {
            assertTrue(it.matched); assertEquals(HeadingKeyword.APPENDIX, it.keyword)
        }
        HeadingPatterns.classify("IV. Results").let {
            assertTrue(it.matched); assertEquals(2, it.levelHint)
        }
        HeadingPatterns.classify("INTRODUCTION").let {
            assertTrue(it.matched); assertNull(it.levelHint)
        }
    }

    @Test
    fun `ordinary sentences are not heading patterns`() {
        assertFalse(HeadingPatterns.classify("The quick brown fox jumps over the lazy dog.").matched)
        assertFalse(HeadingPatterns.classify("2024 was a good year for reading.").matched)
        assertFalse(HeadingPatterns.classify("Chapter One of the story").matched)
        assertFalse(HeadingPatterns.classify("This is a long sentence that should not be seen as a heading.").matched)
    }
}
