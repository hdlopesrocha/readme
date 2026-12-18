package com.pdfreader.feature.ocr

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.text.TextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTextMapperTest {

    @Test
    fun `paragraphs map to normalised OCR text blocks in reading order`() {
        val paragraphs = listOf(
            OcrParagraphInput(
                lines = listOf(
                    OcrLineInput("Capítulo 1", PageRect(0.10f, 0.10f, 0.40f, 0.13f), 0.92f),
                    OcrLineInput("Introdução geral", PageRect(0.10f, 0.14f, 0.55f, 0.17f), 0.88f),
                ),
                bounds = PageRect(0.10f, 0.10f, 0.55f, 0.17f),
            ),
            OcrParagraphInput(
                lines = listOf(OcrLineInput("   ", PageRect(0.1f, 0.3f, 0.2f, 0.32f), null)),
                bounds = PageRect(0.1f, 0.3f, 0.2f, 0.32f),
            ),
            OcrParagraphInput(
                lines = listOf(OcrLineInput("Texto reconhecido na página.", PageRect(0.12f, 0.40f, 0.80f, 0.43f), null)),
                bounds = PageRect(0.12f, 0.40f, 0.80f, 0.43f),
            ),
        )
        val blocks = OcrTextMapper.toBlocks("doc", 3, paragraphs)
        assertEquals(2, blocks.size)
        val first = blocks[0]
        assertEquals("doc:p3:b0", first.id)
        assertEquals("doc", first.documentId)
        assertEquals(3, first.pageIndex)
        assertEquals(0, first.orderIndex)
        assertEquals("Capítulo 1 Introdução geral", first.text)
        assertEquals(BlockType.PARAGRAPH, first.type)
        assertTrue(first.isOcr)
        assertEquals(PageRect(0.10f, 0.10f, 0.55f, 0.17f), first.bounds)
        assertEquals("doc:p3:b1", blocks[1].id)
        assertEquals(1, blocks[1].orderIndex)
        assertTrue(blocks.all { it.bounds.left in 0f..1f && it.bounds.bottom in 0f..1f })
    }

    @Test
    fun `confidence is normalised and averaged over available lines`() {
        val paragraphs = listOf(
            OcrParagraphInput(
                lines = listOf(
                    OcrLineInput("a", PageRect(0f, 0f, 0.1f, 0.1f), 0.8f),
                    OcrLineInput("b", PageRect(0f, 0.1f, 0.1f, 0.2f), 90f),
                    OcrLineInput("c", PageRect(0f, 0.2f, 0.1f, 0.3f), null),
                ),
                bounds = PageRect(0f, 0f, 0.1f, 0.3f),
            ),
        )
        val avg = OcrTextMapper.averageConfidence(paragraphs)
        assertEquals(0.85f, avg!!, 0.0001f)
        assertNull(OcrTextMapper.averageConfidence(listOf(OcrParagraphInput(listOf(OcrLineInput("x", PageRect.EMPTY, null)), PageRect.EMPTY))))
        assertNull(OcrTextMapper.normalizeConfidence(Float.NaN))
        assertEquals(1f, OcrTextMapper.normalizeConfidence(150f)!!, 0.0001f)
        assertEquals(0.03f, OcrTextMapper.normalizeConfidence(3f)!!, 0.0001f)
    }

    @Test
    fun `lines of paragraphs feed structure analysis with normalised bounds`() {
        val paragraphs = listOf(
            OcrParagraphInput(
                lines = listOf(OcrLineInput("  Linha um  ", PageRect(0.1f, 0.2f, 0.9f, 0.22f), 0.9f)),
                bounds = PageRect(0.1f, 0.2f, 0.9f, 0.22f),
            ),
        )
        val lines = OcrTextMapper.linesOf(paragraphs)
        assertEquals(1, lines.size)
        assertEquals("  Linha um  ", lines[0].text)
        assertEquals(TextNormalizer.collapseWhitespace(lines[0].text), "Linha um")
        assertEquals(0.2f, lines[0].bounds.top, 0.0001f)
        assertEquals(0f, lines[0].fontSize, 0.0001f)
    }
}
