package com.pdfreader.feature.documentstructure.analysis

enum class HeadingKeyword { CHAPTER, PART, SECTION, APPENDIX, NONE }

/**
 * Result of matching a heading numbering/keyword pattern. [levelHint] is a provisional
 * level in a numbering scheme where keyword levels (PART < CHAPTER < SECTION) and numbering
 * depth are comparable; the document-level normaliser shifts levels so the shallowest
 * heading starts at level 1.
 */
data class HeadingPatternMatch(
    val matched: Boolean,
    val levelHint: Int?,
    val keyword: HeadingKeyword,
    val numberingDepth: Int = 0,
    val number: String? = null,
) {
    companion object {
        val NONE = HeadingPatternMatch(false, null, HeadingKeyword.NONE)
    }
}

/**
 * Heading patterns in English and Portuguese. Supports "Chapter 1", "Chapter 1.2",
 * "Capítulo 1", "Part II", "Parte 2", "Section 2.3", "Secção 2.1", "Seção 2.1",
 * "Appendix A", "Apêndice B", "Anexo 1", bare decimal numbering "2.3.1 Title",
 * Roman numeral headings "IV. Results" and a small set of unnumbered keyword headings.
 */
object HeadingPatterns {

    private const val RAW_NUM = "([0-9]{1,2}(?:\\.[0-9]{1,2}){0,4})"

    private val chapterRegex = Regex(
        "^(chapter|cap[íi]tulo|capitulo|part|parte|book|livro)\\s+([0-9]+(?:\\.[0-9]+)?|[ivxlcdm]+)\\b(?:\\s*[:.\\-–—]\\s*|\\s+)?(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val sectionRegex = Regex(
        "^(section|sec[çc][ãa]o|se[cç][ãa]o|subsection|subsec[çc][ãa]o)\\s+$RAW_NUM\\b\\.?\\s*[:.\\-–—]?\\s*(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val sectionNoNumberRegex = Regex(
        "^(section|sec[çc][ãa]o|se[cç][ãa]o|subsection|subsec[çc][ãa]o)\\s*[:.\\-–—]?\\s+(\\S.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val appendixRegex = Regex(
        "^(appendix|ap[êe]ndice|apendice|anexo)\\s+([0-9]+|[a-z]|[ivxlcdm]+)\\b(?:\\s*[:.\\-–—]\\s*|\\s+)?(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val numberedRegex = Regex("^$RAW_NUM\\.?\\s+([A-Za-zÀ-ÿ].*)$")
    private val romanRegex = Regex("^([IVXLCDM]{1,6})\\.\\s+([A-ZÀ-Ý].*)$")
    private val upperKeywordRegex = Regex(
        "^(INTRODUCTION|INTRODUÇÃO|INTRODUCAO|CONCLUSION|CONCLUSÕES|CONCLUSOES|CONCLUSÃO|CONCLUSAO|" +
            "REFERENCES|REFERÊNCIAS|REFERENCIAS|BIBLIOGRAPHY|BIBLIOGRAFIA|ACKNOWLEDGMENTS|ACKNOWLEDGEMENTS|" +
            "AGRADECIMENTOS|ABSTRACT|RESUMO|INDEX|ÍNDICE|INDICE|GLOSSARY|GLOSSÁRIO|GLOSSARIO|" +
            "PREFACE|PREFÁCIO|PREFACIO|FOREWORD|PROLOGUE|EPILOGUE|EPÍLOGO|APPENDICES|ANEXOS)$",
    )

    fun classify(rawText: String): HeadingPatternMatch {
        val text = rawText.trim().trimEnd('.', ' ')
        if (text.isEmpty() || text.length > 120) return HeadingPatternMatch.NONE

        appendixRegex.matchEntire(text)?.let { m ->
            val label = m.groupValues[2]
            return HeadingPatternMatch(true, 1, HeadingKeyword.APPENDIX, 0, label)
        }

        chapterRegex.matchEntire(text)?.let { m ->
            val word = m.groupValues[1].lowercase()
            val keyword = if (word.startsWith("part") || word.startsWith("parte") || word.startsWith("book") || word.startsWith("livro")) {
                HeadingKeyword.PART
            } else {
                HeadingKeyword.CHAPTER
            }
            val number = m.groupValues[2]
            val depth = number.count { it == '.' } + 1
            val base = if (keyword == HeadingKeyword.PART) 1 else 2
            val level = base + (depth - 1)
            return HeadingPatternMatch(true, level, keyword, depth, number)
        }

        sectionRegex.matchEntire(text)?.let { m ->
            val number = m.groupValues[2]
            val depth = number.count { it == '.' } + 1
            return HeadingPatternMatch(true, 1 + depth, HeadingKeyword.SECTION, depth, number)
        }

        sectionNoNumberRegex.matchEntire(text)?.let {
            return HeadingPatternMatch(true, 2, HeadingKeyword.SECTION, 0, null)
        }

        numberedRegex.matchEntire(text)?.let { m ->
            val number = m.groupValues[1]
            val title = m.groupValues[2]
            if (title.any { it.isLetter() }) {
                val depth = number.count { it == '.' } + 1
                return HeadingPatternMatch(true, 1 + depth, HeadingKeyword.NONE, depth, number)
            }
        }

        romanRegex.matchEntire(text)?.let { m ->
            return HeadingPatternMatch(true, 2, HeadingKeyword.NONE, 0, m.groupValues[1])
        }

        if (upperKeywordRegex.matches(text)) {
            return HeadingPatternMatch(true, null, HeadingKeyword.NONE, 0, null)
        }

        return HeadingPatternMatch.NONE
    }
}
