package com.example.export

import android.content.Context
import com.example.epub.LoadedEpubBook
import com.example.ocr.StructureDetector
import com.example.ocr.StructuredBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure Kotlin offline EPUB-to-Word (`.docx`) converter using OpenXML + [ZipOutputStream].
 * Maps `<h1>` -> `Heading1`, `<h2>` -> `Heading2`, `<ul><li>` -> bullet list paragraphs,
 * `<ol><li>` -> numbered/alpha list paragraphs, and `<p>` -> justified `Normal` paragraphs
 * with full Tamil UTF-8 font support and zero third-party libraries.
 */
class EpubToDocxExporter(private val context: Context) {

    suspend fun export(book: LoadedEpubBook): ExportedDocument = withContext(Dispatchers.IO) {
        val outputDir = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }
        val safeBase = sanitizeFileName(book.title)
        val fileName = "${safeBase}.docx"
        val outputFile = File(outputDir, fileName)
        if (outputFile.exists()) outputFile.delete()

        FileOutputStream(outputFile).buffered().use { fos ->
            ZipOutputStream(fos, StandardCharsets.UTF_8).use { zip ->
                writeEntry(zip, "[Content_Types].xml", buildContentTypesXml())
                writeEntry(zip, "_rels/.rels", buildRootRelsXml())
                writeEntry(zip, "word/_rels/document.xml.rels", buildDocumentRelsXml())
                writeEntry(zip, "word/styles.xml", buildStylesXml())
                writeEntry(zip, "word/numbering.xml", buildNumberingXml())
                writeEntry(zip, "word/document.xml", buildDocumentXml(book))
            }
        }

        ExportedDocument(
            file = outputFile,
            fileName = fileName,
            mimeType = MIME_DOCX,
            fileSizeBytes = outputFile.length(),
        )
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildContentTypesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
          <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
          <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
          <Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>
        </Types>
    """.trimIndent()

    private fun buildRootRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
        </Relationships>
    """.trimIndent()

    private fun buildDocumentRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
          <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>
        </Relationships>
    """.trimIndent()

    private fun buildStylesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:docDefaults>
            <w:rPrDefault>
              <w:rPr>
                <w:rFonts w:ascii="Noto Sans Tamil" w:hAnsi="Noto Sans Tamil" w:eastAsia="Noto Sans Tamil" w:cs="Noto Sans Tamil"/>
                <w:sz w:val="22"/>
                <w:szCs w:val="22"/>
              </w:rPr>
            </w:rPrDefault>
          </w:docDefaults>
          <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
            <w:name w:val="Normal"/>
            <w:pPr>
              <w:spacing w:after="160" w:line="396" w:lineRule="auto"/>
              <w:jc w:val="both"/>
            </w:pPr>
            <w:rPr>
              <w:rFonts w:ascii="Noto Sans Tamil" w:hAnsi="Noto Sans Tamil" w:cs="Noto Sans Tamil"/>
              <w:sz w:val="22"/>
              <w:szCs w:val="22"/>
            </w:rPr>
          </w:style>
          <w:style w:type="paragraph" w:styleId="Heading1">
            <w:name w:val="heading 1"/>
            <w:basedOn w:val="Normal"/>
            <w:next w:val="Normal"/>
            <w:pPr>
              <w:keepNext/>
              <w:spacing w:before="320" w:after="140" w:line="312" w:lineRule="auto"/>
              <w:jc w:val="left"/>
              <w:outlineLvl w:val="0"/>
            </w:pPr>
            <w:rPr>
              <w:rFonts w:ascii="Noto Sans Tamil" w:hAnsi="Noto Sans Tamil" w:cs="Noto Sans Tamil"/>
              <w:b/>
              <w:bCs/>
              <w:sz w:val="38"/>
              <w:szCs w:val="38"/>
              <w:color w:val="1E3A5F"/>
            </w:rPr>
          </w:style>
          <w:style w:type="paragraph" w:styleId="Heading2">
            <w:name w:val="heading 2"/>
            <w:basedOn w:val="Normal"/>
            <w:next w:val="Normal"/>
            <w:pPr>
              <w:keepNext/>
              <w:spacing w:before="260" w:after="120" w:line="324" w:lineRule="auto"/>
              <w:jc w:val="left"/>
              <w:outlineLvl w:val="1"/>
            </w:pPr>
            <w:rPr>
              <w:rFonts w:ascii="Noto Sans Tamil" w:hAnsi="Noto Sans Tamil" w:cs="Noto Sans Tamil"/>
              <w:b/>
              <w:bCs/>
              <w:sz w:val="30"/>
              <w:szCs w:val="30"/>
              <w:color w:val="2C4A6E"/>
            </w:rPr>
          </w:style>
        </w:styles>
    """.trimIndent()

    private fun buildNumberingXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <!-- Abstract 1: Decimal ordered list (1., 2., 3.) -->
          <w:abstractNum w:abstractNumId="1">
            <w:lvl w:ilvl="0">
              <w:start w:val="1"/>
              <w:numFmt w:val="decimal"/>
              <w:lvlText w:val="%1."/>
              <w:lvlJc w:val="left"/>
              <w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr>
            </w:lvl>
          </w:abstractNum>
          <!-- Abstract 2: Bullet list -->
          <w:abstractNum w:abstractNumId="2">
            <w:lvl w:ilvl="0">
              <w:numFmt w:val="bullet"/>
              <w:lvlText w:val="&#x2022;"/>
              <w:lvlJc w:val="left"/>
              <w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr>
            </w:lvl>
          </w:abstractNum>
          <!-- Abstract 3: Lowercase letter ordered list (a., b., c.) -->
          <w:abstractNum w:abstractNumId="3">
            <w:lvl w:ilvl="0">
              <w:start w:val="1"/>
              <w:numFmt w:val="lowerLetter"/>
              <w:lvlText w:val="%1."/>
              <w:lvlJc w:val="left"/>
              <w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr>
            </w:lvl>
          </w:abstractNum>
          <!-- Abstract 4: Uppercase letter ordered list (A., B., C.) -->
          <w:abstractNum w:abstractNumId="4">
            <w:lvl w:ilvl="0">
              <w:start w:val="1"/>
              <w:numFmt w:val="upperLetter"/>
              <w:lvlText w:val="%1."/>
              <w:lvlJc w:val="left"/>
              <w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr>
            </w:lvl>
          </w:abstractNum>
          <w:num w:numId="1"><w:abstractNumId w:val="1"/></w:num>
          <w:num w:numId="2"><w:abstractNumId w:val="2"/></w:num>
          <w:num w:numId="3"><w:abstractNumId w:val="3"/></w:num>
          <w:num w:numId="4"><w:abstractNumId w:val="4"/></w:num>
        </w:numbering>
    """.trimIndent()

    private fun buildDocumentXml(book: LoadedEpubBook): String {
        val bodyContent = buildString {
            // Document Title & Author header
            appendLine(buildStyledParagraph("Heading1", book.title))
            if (book.author.isNotBlank()) {
                appendLine(buildStyledParagraph("Normal", book.author))
            }

            book.chapters.forEachIndexed { chapterIndex, chapter ->
                if (chapterIndex > 0) {
                    appendLine("""    <w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }

                appendLine(buildPageMarkerParagraph("Page ${chapter.pageNumber}"))

                val blocks = if (!chapter.bodyHtml.isNullOrBlank()) {
                    StructureDetector.parseHtmlToBlocks(chapter.bodyHtml)
                } else {
                    chapter.text
                        .split(Regex("\n\\s*\n+"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .map { StructuredBlock.Paragraph(it) }
                }

                blocks.forEach { block ->
                    when (block) {
                        is StructuredBlock.Heading1 -> {
                            appendLine(buildStyledParagraph("Heading1", block.text))
                        }
                        is StructuredBlock.Heading2 -> {
                            appendLine(buildStyledParagraph("Heading2", block.text))
                        }
                        is StructuredBlock.BulletList -> {
                            block.items.forEach { item ->
                                appendLine(buildListParagraph(numId = 2, text = item))
                            }
                        }
                        is StructuredBlock.OrderedList -> {
                            if (block.isTamilList) {
                                // Preserve literal Tamil markers (அ., ஆ., இ., க., etc.) intact.
                                block.items.forEach { item ->
                                    val label = if (item.text.startsWith(item.marker)) {
                                        item.text
                                    } else {
                                        "${item.marker} ${item.text}"
                                    }
                                    appendLine(buildIndentedParagraph(label))
                                }
                            } else {
                                val numId = when (block.listType) {
                                    "a" -> 3
                                    "A" -> 4
                                    else -> 1
                                }
                                block.items.forEach { item ->
                                    appendLine(buildListParagraph(numId = numId, text = item.text))
                                }
                            }
                        }
                        is StructuredBlock.Paragraph -> {
                            appendLine(buildStyledParagraph("Normal", block.text))
                        }
                    }
                }
            }
        }

        return """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
            $bodyContent
                <w:sectPr>
                  <w:pgSz w:w="11906" w:h="16838"/>
                  <w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/>
                </w:sectPr>
              </w:body>
            </w:document>
        """.trimIndent()
    }

    private fun buildStyledParagraph(styleId: String, text: String): String {
        val safe = escapeXmlPreservingBreaks(text)
        return """    <w:p><w:pPr><w:pStyle w:val="$styleId"/></w:pPr>$safe</w:p>"""
    }

    private fun buildPageMarkerParagraph(text: String): String {
        val safe = StructureDetector.escapeXml(StructureDetector.stripInvalidXmlChars(text))
        return """    <w:p><w:pPr><w:spacing w:before="120" w:after="120"/><w:jc w:val="left"/></w:pPr><w:r><w:rPr><w:sz w:val="18"/><w:szCs w:val="18"/><w:color w:val="666159"/></w:rPr><w:t xml:space="preserve">$safe</w:t></w:r></w:p>"""
    }

    private fun buildListParagraph(numId: Int, text: String): String {
        val safe = escapeXmlPreservingBreaks(text)
        return """    <w:p><w:pPr><w:pStyle w:val="Normal"/><w:numPr><w:ilvl w:val="0"/><w:numId w:val="$numId"/></w:numPr><w:spacing w:after="80" w:line="384" w:lineRule="auto"/><w:jc w:val="both"/></w:pPr>$safe</w:p>"""
    }

    private fun buildIndentedParagraph(text: String): String {
        val safe = escapeXmlPreservingBreaks(text)
        return """    <w:p><w:pPr><w:pStyle w:val="Normal"/><w:ind w:left="720" w:hanging="360"/><w:spacing w:after="80" w:line="384" w:lineRule="auto"/><w:jc w:val="both"/></w:pPr>$safe</w:p>"""
    }

    private fun escapeXmlPreservingBreaks(raw: String): String {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n")
        return lines.mapIndexed { idx, line ->
            val escaped = StructureDetector.escapeXml(StructureDetector.stripInvalidXmlChars(line))
            val run = """<w:r><w:t xml:space="preserve">$escaped</w:t></w:r>"""
            if (idx < lines.lastIndex) "$run<w:r><w:br/></w:r>" else run
        }.joinToString("")
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.', ' ')
            .take(80)
            .ifEmpty { "exported_book" }

    companion object {
        const val MIME_DOCX =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    }
}
