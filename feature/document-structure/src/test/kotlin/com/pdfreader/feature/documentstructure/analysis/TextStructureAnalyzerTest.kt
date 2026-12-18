package com.pdfreader.feature.documentstructure.analysis

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.ExtractedTextLine
import com.pdfreader.core.common.model.SectionSource
import com.pdfreader.core.common.model.TocEntry
import com.pdfreader.feature.documentstructure.DocumentStructureService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextStructureAnalyzerTest {

    private val analyzer = TextStructureAnalyzer()

    private fun line(
        text: String,
        top: Float,
        size: Float = 11f,
        bold: Boolean = false,
        left: Float = 0.1f,
        right: Float = 0.9f,
    ): ExtractedTextLine = ExtractedTextLine(
        text = text,
        bounds = com.pdfreader.core.common.model.PageRect(left, top, right, top + 0.02f),
        fontSize = size,
        fontName = if (bold) "TimesNewRomanPS-BoldMT" else "TimesNewRomanPSMT",
        bold = bold,
    )

    private fun page(index: Int, vararg lines: ExtractedTextLine): PageLines =
        PageLines(index, 595f, 842f, lines.toList())

    private fun bodyParagraph(startTop: Float, prefix: String, lineCount: Int = 3): List<ExtractedTextLine> =
        (0 until lineCount).map { i ->
            val text = when (i) {
                0 -> "$prefix first line with enough words to look like a real body line of text"
                lineCount - 1 -> "$prefix final line."
                else -> "$prefix continuation line number ${i + 1} of the paragraph."
            }
            line(text, startTop + i * 0.022f)
        }

    @Test
    fun `profile uses character weighted mode as body font size`() {
        val page = page(
            0,
            line("A short heading", 0.1f, size = 18f, bold = true),
            line("body body body body body body body body body body body body", 0.2f, size = 11f),
            line("more body more body more body more body more body", 0.23f, size = 11f),
        )
        val profile = analyzer.buildProfile(listOf(page))
        assertEquals(11f, profile.bodyFontSize, 0.01f)
        assertTrue(profile.headingSizes.contains(18f))
    }

    @Test
    fun `chapters, subsections and portuguese headings produce hierarchy`() {
        val page0 = page(
            0,
            line("Chapter 1", 0.10f, size = 16f, bold = true),
            *bodyParagraph(0.14f, "Alpha").toTypedArray(),
            line("1.1 Background", 0.26f, size = 14f, bold = true),
            *bodyParagraph(0.30f, "Beta", 2).toTypedArray(),
            line("1.1.1 Details", 0.40f, size = 13f, bold = true),
            *bodyParagraph(0.44f, "Gamma", 2).toTypedArray(),
            line("Capítulo 2", 0.60f, size = 16f, bold = true),
            *bodyParagraph(0.64f, "Delta", 2).toTypedArray(),
        )
        val page1 = page(1, *bodyParagraph(0.2f, "Epsilon", 4).toTypedArray())
        val profile = analyzer.buildProfile(listOf(page0, page1))
        assertEquals(11f, profile.bodyFontSize, 0.01f)

        val a0 = analyzer.analyzePage(page0, profile)
        val headings = a0.blocks.filter { it.type == BlockType.HEADING }.map { it.text }
        assertEquals(listOf("Chapter 1", "1.1 Background", "1.1.1 Details", "Capítulo 2"), headings)
        // Body paragraphs are merged, not emitted line by line.
        assertEquals(4, a0.blocks.count { it.type == BlockType.PARAGRAPH })
        assertTrue(a0.blocks.first { it.type == BlockType.PARAGRAPH }.text.startsWith("Alpha first line"))

        val acc = StructureAccumulator()
        acc.addPage(a0)
        acc.addPage(analyzer.analyzePage(page1, profile))
        val result = acc.finalize(2)
        val titles = result.sections.map { it.title }
        assertEquals(listOf("Chapter 1", "1.1 Background", "1.1.1 Details", "Capítulo 2"), titles)
        assertEquals(listOf(1, 2, 3, 1), result.sections.map { it.level })
        assertEquals(listOf(-1, 0, 1, -1), result.sections.map { it.parentIndex })
        assertEquals(0, result.sections.last().startPage)
        assertEquals(1, result.sections.last().endPage)
        assertEquals(0, result.sections[0].endPage)
    }

    @Test
    fun `hyphenated line breaks are joined`() {
        val p = page(
            0,
            line("This is an exam-", 0.2f),
            line("ple of hyphenation inside a paragraph that continues.", 0.222f),
            line("And it ends here.", 0.244f),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        val paragraph = analysis.blocks.single { it.type == BlockType.PARAGRAPH }
        assertTrue(paragraph.text.startsWith("This is an example of hyphenation"))
    }

    @Test
    fun `repeated running headers and page numbers are confirmed while unique edge lines become paragraphs`() {
        val pages = (0 until 4).map { idx ->
            page(
                idx,
                line("Running Header of the Book", 0.02f, size = 9f),
                line("Unique top line " + listOf("alpha", "beta", "gamma", "delta")[idx], 0.045f, size = 11f),
                *bodyParagraph(0.2f, "Body$idx").toTypedArray(),
                line("${idx + 1}", 0.965f, size = 9f, left = 0.45f, right = 0.55f),
            )
        }
        val profile = analyzer.buildProfile(pages)
        val acc = StructureAccumulator()
        val analyses = pages.map { analyzer.analyzePage(it, profile) }
        analyses.forEach { acc.addPage(it) }
        val result = acc.finalize(4)

        val first = analyses[0]
        assertEquals(BlockType.HEADER, first.blocks.first { it.text.startsWith("Running Header") }.type)
        assertEquals(BlockType.FOOTER, first.blocks.first { it.text == "1" }.type)
        // "Running Header" (order 0) and page number (last order) are confirmed; the unique
        // top line (order 1) is retyped as a paragraph on every page.
        assertTrue(result.headerFooterBlocks.contains(0 to 0))
        assertTrue(result.headerFooterBlocks.any { it.first == 0 && it.second != 0 })
        assertEquals(4, result.retypeBlocks.count { it.newType == BlockType.PARAGRAPH })
        assertTrue(result.retypeBlocks.all { it.orderIndex == 1 })
    }

    @Test
    fun `footnotes are detected and continuation lines are attached`() {
        val p = page(
            0,
            *bodyParagraph(0.25f, "Main").toTypedArray(),
            line("1 This is a footnote explaining the source of the claim", 0.88f, size = 9f),
            line("which continues on the following line of the footnote.", 0.90f, size = 9f),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        val footnotes = analysis.blocks.filter { it.type == BlockType.FOOTNOTE }
        assertEquals(1, footnotes.size)
        assertTrue(footnotes.single().text.contains("which continues on the following line"))
    }

    @Test
    fun `list items keep their reading order as separate blocks`() {
        val p = page(
            0,
            *bodyParagraph(0.2f, "Intro", 2).toTypedArray(),
            line("• First item of the list", 0.32f),
            line("• Second item of the list", 0.342f),
            line("• Third item of the list", 0.364f),
            *bodyParagraph(0.42f, "After", 2).toTypedArray(),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        val items = analysis.blocks.filter { it.type == BlockType.LIST_ITEM }.map { it.text }
        assertEquals(listOf("• First item of the list", "• Second item of the list", "• Third item of the list"), items)
        assertEquals(BlockType.PARAGRAPH, analysis.blocks.first().type)
    }

    @Test
    fun `two column pages are read column by column below full width titles`() {
        val leftLines = (0 until 6).map { i -> line("Left column sentence ${'A' + i} with words", 0.2f + i * 0.022f, left = 0.08f, right = 0.46f) }
        val rightLines = (0 until 6).map { i -> line("Right column sentence ${'A' + i} with words", 0.2f + i * 0.022f, left = 0.54f, right = 0.92f) }
        val p = page(
            0,
            line("A Title Spanning Both Columns", 0.08f, size = 18f, bold = true, left = 0.2f, right = 0.8f),
            *(leftLines + rightLines).toTypedArray(),
        )
        val profile = analyzer.buildProfile(listOf(p))
        val analysis = analyzer.analyzePage(p, profile)
        assertEquals(BlockType.TITLE, analysis.blocks[0].type)
        val paragraphs = analysis.blocks.filter { it.type == BlockType.PARAGRAPH }
        assertEquals(2, paragraphs.size)
        assertTrue(paragraphs[0].text.startsWith("Left column sentence A"))
        assertTrue(paragraphs[0].text.contains("Left column sentence F"))
        assertFalse(paragraphs[0].text.contains("Right column"))
        assertTrue(paragraphs[1].text.startsWith("Right column sentence A"))

        val acc = StructureAccumulator()
        acc.addPage(analysis)
        val result = acc.finalize(1)
        assertEquals("A Title Spanning Both Columns", result.title)
        assertTrue(result.sections.isEmpty())
    }

    @Test
    fun `outline entries override heuristic levels and synthesise missing headings`() {
        val p0 = page(
            0,
            line("Chapter 1: Beginnings", 0.1f, size = 16f, bold = true),
            *bodyParagraph(0.15f, "Body").toTypedArray(),
            line("Background", 0.35f, size = 14f, bold = true),
            *bodyParagraph(0.4f, "More").toTypedArray(),
        )
        val p1 = page(1, *bodyParagraph(0.2f, "Second").toTypedArray())
        val profile = analyzer.buildProfile(listOf(p0, p1))
        val acc = StructureAccumulator(
            outline = listOf(
                TocEntry("Chapter 1: Beginnings", 1, 0),
                TocEntry("Background", 3, 0),
                TocEntry("Synthesised Section", 2, 1),
            ),
        )
        acc.addPage(analyzer.analyzePage(p0, profile))
        acc.addPage(analyzer.analyzePage(p1, profile))
        val result = acc.finalize(2)
        val sections = result.sections
        assertEquals(3, sections.size)
        assertEquals("Chapter 1: Beginnings", sections[0].title)
        assertEquals(1, sections[0].level)
        assertEquals(SectionSource.OUTLINE, sections[0].source)
        assertEquals("Background", sections[1].title)
        assertEquals(3, sections[1].level)
        assertEquals(0, sections[1].parentIndex)
        assertEquals("Synthesised Section", sections[2].title)
        assertEquals(2, sections[2].level)
        assertEquals(0, sections[2].parentIndex)
        assertEquals(1, sections[2].startPage)
        assertEquals(1, sections[0].endPage)
        assertEquals(0, sections[1].endPage)
    }

    @Test
    fun `table of contents dot leaders are not treated as headings and tables are detected`() {
        val p = page(
            0,
            line("Chapter 1 ............... 5", 0.2f),
            line("Name      Value      Notes", 0.3f),
            line("Alpha     10         first row", 0.322f),
            *bodyParagraph(0.4f, "Closing").toTypedArray(),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        assertTrue(analysis.blocks.none { it.type == BlockType.HEADING })
        assertEquals(2, analysis.blocks.count { it.type == BlockType.TABLE })
        assertNotNull(analysis.blocks.firstOrNull { it.text.contains("Alpha") })
    }

    @Test
    fun `sample page indices are stratified`() {
        assertEquals(listOf(0, 1, 2), DocumentStructureService.samplePageIndices(3, 16))
        val samples = DocumentStructureService.samplePageIndices(500, 16)
        assertEquals(16, samples.size)
        assertEquals(0, samples.first())
        assertEquals(499, samples.last())
        assertTrue(samples == samples.sorted() && samples.distinct().size == 16)
    }

    @Test
    fun `footnote-like lines in the bottom zone are footnotes even when they start with a number`() {
        val p = page(
            0,
            *bodyParagraph(0.2f, "Main").toTypedArray(),
            line("1 Alternative energy measures and relaxation schemes are also feasible for this case.", 0.88f, size = 11f),
            line("2 Second footnote marker line in the bottom area of the page.", 0.91f, size = 11f),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        assertTrue(analysis.headingCandidates.isEmpty())
        assertEquals(2, analysis.blocks.count { it.type == BlockType.FOOTNOTE })
    }

    @Test
    fun `large title on the first page is a TITLE block instead of a section`() {
        val p = page(
            0,
            line("Constrained Elastic Surface Nets: Generating Smooth", 0.12f, size = 15f, bold = true, left = 0.15f, right = 0.85f),
            line("Surfaces from Binary Segmented Data", 0.145f, size = 15f, bold = true, left = 0.2f, right = 0.8f),
            *bodyParagraph(0.3f, "Body").toTypedArray(),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        val title = analysis.blocks.filter { it.type == BlockType.TITLE }
        assertEquals(1, title.size)
        assertEquals("Constrained Elastic Surface Nets: Generating Smooth Surfaces from Binary Segmented Data", title.single().text)
        assertTrue(analysis.headingCandidates.isEmpty())
    }

    @Test
    fun `numbered bibliography entries are list items rather than headings`() {
        // On a later page ("References" on page 1 would legitimately be taken for the document title).
        val p = page(
            3,
            line("References", 0.6f, size = 16f, bold = true),
            line("5. J. Foley, A. vanDam, S. Feiner, and J. Hughes. Computer graphics.", 0.68f),
            line("6. S. Gibson. 3D chainmail: a fast algorithm for animating deformable objects.", 0.70f),
            line("7. S. Gibson. Calculating distance maps for smooth surfaces (1998).", 0.72f),
            line("8. Foley, Computer graphics, Addison-Wesley, 1990.", 0.74f),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        assertEquals(listOf("References"), analysis.headingCandidates.map { it.text })
        assertEquals(4, analysis.blocks.count { it.type == BlockType.LIST_ITEM })
    }

    @Test
    fun `plain numbered headings are still detected while citation-like numbered lines are not`() {
        val p = page(
            0,
            line("1 Background", 0.2f, size = 11f),
            *bodyParagraph(0.24f, "Alpha", 2).toTypedArray(),
            line("9. A. Smith. A numbered reference entry in the middle of a page (2001).", 0.5f),
            *bodyParagraph(0.6f, "Beta", 2).toTypedArray(),
        )
        val analysis = analyzer.analyzePage(p, analyzer.buildProfile(listOf(p)))
        assertEquals(listOf("1 Background"), analysis.headingCandidates.map { it.text })
        assertTrue(analysis.blocks.none { it.type == BlockType.HEADING && it.text.startsWith("9.") })
    }
}
