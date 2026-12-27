package com.example.ocr

import java.util.Locale

data class OcrLine(
    val text: String,
    val top: Int,
    val bottom: Int,
    val left: Int,
    val right: Int,
) {
    val height: Int
        get() = (bottom - top).coerceAtLeast(0)

    val centerY: Int
        get() = (top + bottom) / 2
}

data class DetectedHeading(
    val level: Int, // 1 for <h1>, 2 for <h2>
    val text: String,
)

data class OrderedItem(
    val text: String,
    val marker: String,
    val preserveLiteralMarker: Boolean = false,
)

sealed interface StructuredBlock {
    data class Heading1(val text: String) : StructuredBlock
    data class Heading2(val text: String) : StructuredBlock
    data class BulletList(val items: List<String>) : StructuredBlock
    data class OrderedList(
        val items: List<OrderedItem>,
        val listType: String? = null, // "a", "A", or null for default decimal
        val isTamilList: Boolean = false,
    ) : StructuredBlock
    data class Paragraph(val text: String) : StructuredBlock
}

/**
 * Classifies Tesseract bounding-box text lines into semantic HTML structure blocks
 * (`<h1>`, `<h2>`, `<ul><li>`, `<ol><li>`, `<p>`) with full English and Tamil UTF-8 support.
 */
object StructureDetector {

    private val DIGIT_ONLY_REGEX = Regex("""^\s*\d{1,5}\s*$""")

    // Bullet symbols commonly emitted by OCR for English and Tamil books
    private val BULLET_PREFIX_REGEX = Regex(
        """^\s*(?:[•●○▪▫‣⁃➢➔]|\-\s+|\*\s+)\s*"""
    )

    // Digits: 1., 2., 1), (1)
    private val DIGIT_LIST_REGEX = Regex("""^\s*\(?(\d{1,3})([\.\)])\s+(.+)$""")

    // English letters: a., b), A., (a)
    private val ALPHA_LIST_REGEX = Regex("""^\s*\(?([a-zA-Z])([\.\)])\s+(.+)$""")

    // Tamil vowels & consonants / uyirmei: அ., ஆ., இ., க., உ., ச., அ)
    private val TAMIL_LIST_REGEX = Regex(
        """^\s*\(?([\u0B85-\u0BB9][\u0BBE-\u0BCD]?)([\.\)])\s+(.+)$"""
    )

    fun classifyLines(
        rawLines: List<OcrLine>,
        pageHeight: Int,
    ): List<StructuredBlock> {
        if (rawLines.isEmpty()) return emptyList()

        // 1. Filter running headers/footers (top/bottom 7%) and standalone digit page numbers.
        val filtered = rawLines.mapNotNull { line ->
            val cleaned = line.text.replace("\r", "").replace("\n", " ").trim()
            if (cleaned.isEmpty()) return@mapNotNull null

            val isEdgeMargin = pageHeight > 0 && (
                line.centerY < (pageHeight * 0.07f) ||
                    line.centerY > (pageHeight * 0.93f)
                )
            if (isEdgeMargin) return@mapNotNull null
            if (DIGIT_ONLY_REGEX.matches(cleaned)) return@mapNotNull null

            line.copy(text = cleaned)
        }

        if (filtered.isEmpty()) return emptyList()

        // 2. Establish body metrics via median line height and median left margin.
        val heights = filtered.map { it.height }.filter { it > 0 }.sorted()
        val medianHeight = if (heights.isNotEmpty()) {
            computeMedian(heights).coerceAtLeast(1.0)
        } else {
            1.0
        }

        val leftMargins = filtered.map { it.left }.sorted()
        val medianLeft = computeMedian(leftMargins)

        // 3. Walk lines sequentially, grouping consecutive headings, lists, continuations, and paragraphs.
        val blocks = mutableListOf<StructuredBlock>()
        val activeParagraphLines = mutableListOf<String>()
        val activeBulletItems = mutableListOf<String>()
        val activeOrderedItems = mutableListOf<OrderedItem>()
        var activeOrderedType: String? = null
        var activeOrderedIsTamil = false

        fun flushParagraph() {
            if (activeParagraphLines.isNotEmpty()) {
                blocks.add(StructuredBlock.Paragraph(activeParagraphLines.joinToString(" ")))
                activeParagraphLines.clear()
            }
        }

        fun flushBulletList() {
            if (activeBulletItems.isNotEmpty()) {
                blocks.add(StructuredBlock.BulletList(activeBulletItems.toList()))
                activeBulletItems.clear()
            }
        }

        fun flushOrderedList() {
            if (activeOrderedItems.isNotEmpty()) {
                blocks.add(
                    StructuredBlock.OrderedList(
                        items = activeOrderedItems.toList(),
                        listType = activeOrderedType,
                        isTamilList = activeOrderedIsTamil,
                    )
                )
                activeOrderedItems.clear()
                activeOrderedType = null
                activeOrderedIsTamil = false
            }
        }

        fun flushAll() {
            flushParagraph()
            flushBulletList()
            flushOrderedList()
        }

        for (line in filtered) {
            val text = line.text
            val heightRatio = line.height / medianHeight
            val wordCount = text.split(Regex("\\s+")).count { it.isNotBlank() }
            val endsWithSentencePunct = text.endsWith('.') || text.endsWith(',')
            val isShortHeadingCandidate = wordCount in 1..11 && !endsWithSentencePunct

            // Heading 1 (>= 1.45x median height)
            if (heightRatio >= 1.45 && isShortHeadingCandidate) {
                flushAll()
                blocks.add(StructuredBlock.Heading1(text))
                continue
            }

            // Heading 2 (>= 1.25x and < 1.45x median height)
            if (heightRatio >= 1.25 && heightRatio < 1.45 && isShortHeadingCandidate) {
                flushAll()
                blocks.add(StructuredBlock.Heading2(text))
                continue
            }

            // Bullet list item
            val bulletMatch = BULLET_PREFIX_REGEX.find(text)
            if (bulletMatch != null && bulletMatch.range.first == 0) {
                val stripped = text.substring(bulletMatch.range.last + 1).trim()
                if (stripped.isNotEmpty()) {
                    flushParagraph()
                    flushOrderedList()
                    activeBulletItems.add(stripped)
                    continue
                }
            }

            // Ordered list: digits (1., 2), (1))
            DIGIT_LIST_REGEX.matchEntire(text)?.let { match ->
                val marker = "${match.groupValues[1]}${match.groupValues[2]}"
                val body = match.groupValues[3].trim()
                if (body.isNotEmpty()) {
                    flushParagraph()
                    flushBulletList()
                    if (activeOrderedItems.isNotEmpty() && (activeOrderedType != null || activeOrderedIsTamil)) {
                        flushOrderedList()
                    }
                    activeOrderedType = null
                    activeOrderedIsTamil = false
                    activeOrderedItems.add(OrderedItem(text = body, marker = marker))
                    continue
                }
            }

            // Ordered list: English letters (a., b), A., (a))
            ALPHA_LIST_REGEX.matchEntire(text)?.let { match ->
                val letter = match.groupValues[1]
                val marker = "$letter${match.groupValues[2]}"
                val body = match.groupValues[3].trim()
                val detectedType = if (letter[0].isUpperCase()) "A" else "a"
                if (body.isNotEmpty()) {
                    flushParagraph()
                    flushBulletList()
                    if (activeOrderedItems.isNotEmpty() && (activeOrderedType != detectedType || activeOrderedIsTamil)) {
                        flushOrderedList()
                    }
                    activeOrderedType = detectedType
                    activeOrderedIsTamil = false
                    activeOrderedItems.add(OrderedItem(text = body, marker = marker))
                    continue
                }
            }

            // Ordered list: Tamil vowels/consonants (அ., ஆ., க., அ))
            TAMIL_LIST_REGEX.matchEntire(text)?.let { match ->
                val tamilMarker = "${match.groupValues[1]}${match.groupValues[2]}"
                val body = match.groupValues[3].trim()
                if (body.isNotEmpty()) {
                    flushParagraph()
                    flushBulletList()
                    if (activeOrderedItems.isNotEmpty() && !activeOrderedIsTamil) {
                        flushOrderedList()
                    }
                    activeOrderedType = null
                    activeOrderedIsTamil = true
                    activeOrderedItems.add(
                        OrderedItem(
                            text = body,
                            marker = tamilMarker,
                            preserveLiteralMarker = true,
                        )
                    )
                    continue
                }
            }

            // Multi-line list continuation when indented past median left margin + 15px
            val isIndentedContinuation = line.left > medianLeft + 15.0
            if (isIndentedContinuation && activeBulletItems.isNotEmpty()) {
                val lastIdx = activeBulletItems.lastIndex
                activeBulletItems[lastIdx] = "${activeBulletItems[lastIdx]} $text"
                continue
            }
            if (isIndentedContinuation && activeOrderedItems.isNotEmpty()) {
                val lastIdx = activeOrderedItems.lastIndex
                val lastItem = activeOrderedItems[lastIdx]
                activeOrderedItems[lastIdx] = lastItem.copy(text = "${lastItem.text} $text")
                continue
            }

            // Standard paragraph line
            flushBulletList()
            flushOrderedList()
            activeParagraphLines.add(text)
        }

        flushAll()
        return blocks
    }

    fun blocksToPlainText(blocks: List<StructuredBlock>): String =
        blocks.joinToString("\n\n") { block ->
            when (block) {
                is StructuredBlock.Heading1 -> block.text
                is StructuredBlock.Heading2 -> block.text
                is StructuredBlock.BulletList -> block.items.joinToString("\n") { "• $it" }
                is StructuredBlock.OrderedList -> block.items.joinToString("\n") { "${it.marker} ${it.text}" }
                is StructuredBlock.Paragraph -> block.text
            }
        }

    fun extractHeadings(blocks: List<StructuredBlock>): List<DetectedHeading> =
        blocks.mapNotNull { block ->
            when (block) {
                is StructuredBlock.Heading1 -> DetectedHeading(level = 1, text = block.text)
                is StructuredBlock.Heading2 -> DetectedHeading(level = 2, text = block.text)
                else -> null
            }
        }

    fun blocksToBodyHtml(blocks: List<StructuredBlock>): String {
        if (blocks.isEmpty()) {
            return """<p class="empty-page">[No text recognized on this page]</p>"""
        }

        var headingCounter = 0
        return blocks.joinToString("\n    ") { block ->
            when (block) {
                is StructuredBlock.Heading1 -> {
                    headingCounter++
                    """<h1 id="h-$headingCounter">${escapeXml(stripInvalidXmlChars(block.text))}</h1>"""
                }
                is StructuredBlock.Heading2 -> {
                    headingCounter++
                    """<h2 id="h-$headingCounter">${escapeXml(stripInvalidXmlChars(block.text))}</h2>"""
                }
                is StructuredBlock.BulletList -> buildString {
                    appendLine("<ul>")
                    block.items.forEach { item ->
                        appendLine("      <li>${escapeXml(stripInvalidXmlChars(item))}</li>")
                    }
                    append("    </ul>")
                }
                is StructuredBlock.OrderedList -> buildString {
                    val attrs = when {
                        block.isTamilList -> """ class="tamil-ol""""
                        block.listType != null -> """ type="${block.listType}""""
                        else -> ""
                    }
                    appendLine("<ol$attrs>")
                    block.items.forEach { item ->
                        val textEscaped = escapeXml(stripInvalidXmlChars(item.text))
                        if (item.preserveLiteralMarker) {
                            val markerEscaped = escapeXml(stripInvalidXmlChars(item.marker))
                            appendLine("""      <li data-marker="$markerEscaped">$markerEscaped $textEscaped</li>""")
                        } else {
                            appendLine("      <li>$textEscaped</li>")
                        }
                    }
                    append("    </ol>")
                }
                is StructuredBlock.Paragraph -> {
                    "<p>${escapeXml(stripInvalidXmlChars(block.text))}</p>"
                }
            }
        }
    }

    /**
     * Parses semantic XHTML/HTML (`<h1>`, `<h2>`, `<h3>`, `<ul><li>`, `<ol><li>`, `<p>`) back
     * into [StructuredBlock]s for offline Word (.docx) export and faithful EPUB previewing.
     */
    fun parseHtmlToBlocks(rawHtml: String): List<StructuredBlock> {
        val cleaned = rawHtml
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), "")
            .replace(Regex("(?is)<head[^>]*>.*?</head>"), "")
            .replace(Regex("(?is)<!--.*?-->"), "")

        val bodySlice = Regex("(?is)<body[^>]*>(.*?)</body>")
            .find(cleaned)?.groupValues?.getOrNull(1) ?: cleaned

        val blockPattern = Regex(
            """(?is)<(h1|h2|h3|ul|ol|p)(\s[^>]*)?>(.*?)</\1>"""
        )
        val liPattern = Regex("""(?is)<li(?:\s[^>]*)?>(.*?)</li>""")

        val blocks = mutableListOf<StructuredBlock>()
        for (match in blockPattern.findAll(bodySlice)) {
            val tag = match.groupValues[1].lowercase(Locale.ROOT)
            val attrs = match.groupValues[2]
            val inner = match.groupValues[3]

            when (tag) {
                "h1" -> {
                    val txt = cleanInlineHtml(inner)
                    if (txt.isNotEmpty()) blocks.add(StructuredBlock.Heading1(txt))
                }
                "h2", "h3" -> {
                    val txt = cleanInlineHtml(inner)
                    if (txt.isNotEmpty()) blocks.add(StructuredBlock.Heading2(txt))
                }
                "ul" -> {
                    val items = liPattern.findAll(inner)
                        .map { cleanInlineHtml(it.groupValues[1]) }
                        .filter { it.isNotEmpty() }
                        .toList()
                    if (items.isNotEmpty()) blocks.add(StructuredBlock.BulletList(items))
                }
                "ol" -> {
                    val typeMatch = Regex("""(?i)type\s*=\s*["']?([aA1])["']?""").find(attrs)
                    val listType = typeMatch?.groupValues?.getOrNull(1)?.takeIf { it == "a" || it == "A" }
                    val isTamil = attrs.contains("tamil-ol", ignoreCase = true)
                    val items = liPattern.findAll(inner).mapIndexed { idx, liMatch ->
                        val rawItem = cleanInlineHtml(liMatch.groupValues[1])
                        val marker = if (isTamil) {
                            TAMIL_LIST_REGEX.find(rawItem)?.let { "${it.groupValues[1]}${it.groupValues[2]}" } ?: "${idx + 1}."
                        } else {
                            "${idx + 1}."
                        }
                        OrderedItem(
                            text = rawItem,
                            marker = marker,
                            preserveLiteralMarker = isTamil,
                        )
                    }.filter { it.text.isNotEmpty() }.toList()
                    if (items.isNotEmpty()) {
                        blocks.add(
                            StructuredBlock.OrderedList(
                                items = items,
                                listType = listType,
                                isTamilList = isTamil,
                            )
                        )
                    }
                }
                "p" -> {
                    val txt = cleanInlineHtml(inner)
                    if (txt.isNotEmpty()) blocks.add(StructuredBlock.Paragraph(txt))
                }
            }
        }

        // Fallback when HTML has text without block tags
        if (blocks.isEmpty()) {
            val plain = cleanInlineHtml(bodySlice)
            if (plain.isNotEmpty()) {
                plain.split(Regex("\n\\s*\n+")).forEach { para ->
                    val trimmed = para.trim()
                    if (trimmed.isNotEmpty()) blocks.add(StructuredBlock.Paragraph(trimmed))
                }
            }
        }

        return blocks
    }

    /**
     * Produces clean, safe, semantic HTML stripped of any dangerous tags or attributes
     * so external EPUBs render headings, lists, and paragraphs accurately in WebView.
     */
    fun sanitizeSemanticHtml(rawHtml: String): String {
        val blocks = parseHtmlToBlocks(rawHtml)
        return if (blocks.isEmpty()) "" else blocksToBodyHtml(blocks)
    }

    private fun cleanInlineHtml(input: String): String {
        val withLineBreaks = input.replace(Regex("(?is)<br\\s*/?>"), "\n")
        val stripped = withLineBreaks.replace(Regex("<[^>]+>"), "")
        return decodeHtmlEntities(stripped)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { it.replace(Regex("[ \t]+"), " ").trim() }
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        val named = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")

        val decimal = Regex("&#(\\d+);").replace(named) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        return Regex("&#[xX]([0-9a-fA-F]+);").replace(decimal) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
    }

    fun stripInvalidXmlChars(input: String): String =
        buildString(input.length) {
            for (ch in input) {
                val valid = ch == '\t' || ch == '\n' || ch == '\r' ||
                    (ch.code in 0x20..0xD7FF) || (ch.code in 0xE000..0xFFFD)
                if (valid) append(ch)
            }
        }

    fun escapeXml(input: String): String =
        buildString(input.length + 16) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }

    private fun computeMedian(sortedValues: List<Int>): Double {
        if (sortedValues.isEmpty()) return 0.0
        val mid = sortedValues.size / 2
        return if (sortedValues.size % 2 == 1) {
            sortedValues[mid].toDouble()
        } else {
            (sortedValues[mid - 1] + sortedValues[mid]) / 2.0
        }
    }
}
