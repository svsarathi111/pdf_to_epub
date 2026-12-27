package com.example.epub

import com.example.ocr.OcrLanguage
import com.example.ocr.PageOcrResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class EpubMetadata(
    val title: String,
    val author: String,
    val language: OcrLanguage,
)

data class GeneratedEpub(
    val file: File,
    val fileName: String,
    val pageCount: Int,
    val fileSizeBytes: Long,
)

/**
 * Self-contained pure Kotlin EPUB 3.0 generator using [ZipOutputStream].
 * Guarantees that `mimetype` is written first as an uncompressed STORED entry.
 */
class EpubBuilder {

    suspend fun build(
        outputDir: File,
        metadata: EpubMetadata,
        pages: List<PageOcrResult>,
    ): GeneratedEpub = withContext(Dispatchers.IO) {
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val safeTitle = metadata.title.trim().ifEmpty { "Converted Book" }
        val safeAuthor = metadata.author.trim().ifEmpty { "Unknown Author" }
        val fileBaseName = sanitizeFileName(safeTitle)
        val fileName = "${fileBaseName}.epub"
        val outputFile = File(outputDir, fileName)

        if (outputFile.exists()) {
            outputFile.delete()
        }

        val bookId = "urn:uuid:${UUID.randomUUID()}"
        val xmlLang = metadata.language.xmlLang
        val modifiedTimestamp = formatIsoUtcNow()

        val sortedPages = pages.sortedBy { it.pageNumber }
        val padWidth = maxOf(4, sortedPages.size.toString().length)
        fun pageEntryName(index: Int): String =
            "page_${(index + 1).toString().padStart(padWidth, '0')}.xhtml"

        FileOutputStream(outputFile).buffered().use { fos ->
            ZipOutputStream(fos, StandardCharsets.UTF_8).use { zip ->
                // 1. EPUB Spec requirement: `mimetype` MUST be first and uncompressed (STORED).
                writeStoredEntry(zip, "mimetype", MIMETYPE_CONTENT.toByteArray(StandardCharsets.US_ASCII))

                // 2. META-INF/container.xml
                writeUtf8Entry(zip, "META-INF/container.xml", buildContainerXml())

                // 3. OEBPS/style.css
                writeUtf8Entry(zip, "OEBPS/style.css", buildStylesheet())

                // 4. Individual XHTML page files in guaranteed numeric order
                sortedPages.forEachIndexed { index, page ->
                    val entryFileName = pageEntryName(index)
                    writeUtf8Entry(
                        zip,
                        "OEBPS/$entryFileName",
                        buildPageXhtml(
                            bookTitle = safeTitle,
                            pageNumber = page.pageNumber,
                            text = page.text,
                            xmlLang = xmlLang,
                        ),
                    )
                }

                // 5. OEBPS/nav.xhtml (EPUB 3 navigation document)
                writeUtf8Entry(
                    zip,
                    "OEBPS/nav.xhtml",
                    buildNavXhtml(
                        bookTitle = safeTitle,
                        pages = sortedPages,
                        xmlLang = xmlLang,
                        pageFileName = ::pageEntryName,
                    ),
                )

                // 6. OEBPS/content.opf (package document)
                writeUtf8Entry(
                    zip,
                    "OEBPS/content.opf",
                    buildContentOpf(
                        bookId = bookId,
                        title = safeTitle,
                        author = safeAuthor,
                        xmlLang = xmlLang,
                        modifiedTimestamp = modifiedTimestamp,
                        pageCount = sortedPages.size,
                        pageFileName = ::pageEntryName,
                    ),
                )
            }
        }

        GeneratedEpub(
            file = outputFile,
            fileName = fileName,
            pageCount = sortedPages.size,
            fileSizeBytes = outputFile.length(),
        )
    }

    private fun writeStoredEntry(zip: ZipOutputStream, entryName: String, content: ByteArray) {
        val crc = CRC32().apply { update(content) }
        val entry = ZipEntry(entryName).apply {
            method = ZipEntry.STORED
            size = content.size.toLong()
            compressedSize = content.size.toLong()
            this.crc = crc.value
        }
        zip.putNextEntry(entry)
        zip.write(content)
        zip.closeEntry()
    }

    private fun writeUtf8Entry(zip: ZipOutputStream, entryName: String, content: String) {
        val entry = ZipEntry(entryName)
        zip.putNextEntry(entry)
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildContainerXml(): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.trimIndent()

    fun buildStylesheet(): String = """
        @charset "UTF-8";

        html, body {
          margin: 0;
          padding: 0;
          font-family: "Noto Sans Tamil", "Noto Serif Tamil", "Latha", "Nirmala UI", "Georgia", serif;
          line-height: 1.6;
          font-size: 1em;
          color: #1c1b19;
          background-color: transparent;
        }

        body {
          padding: 1.2em 1em 2em 1em;
        }

        h1, h2 {
          line-height: 1.35;
          margin-top: 0;
          margin-bottom: 0.75em;
          font-weight: 600;
        }

        p {
          margin: 0 0 0.85em 0;
          text-align: left;
          word-wrap: break-word;
          overflow-wrap: break-word;
        }

        .page-marker {
          display: inline-block;
          font-size: 0.78em;
          letter-spacing: 0.04em;
          text-transform: uppercase;
          color: #666159;
          border-bottom: 1px solid #d8d1c5;
          padding-bottom: 0.2em;
          margin-bottom: 1.1em;
        }

        .empty-page {
          font-style: italic;
          color: #77726a;
        }

        nav ol {
          list-style-type: none;
          padding-left: 0;
          margin: 0;
        }

        nav li {
          margin-bottom: 0.45em;
        }

        nav a {
          color: inherit;
          text-decoration: none;
          border-bottom: 1px solid rgba(128, 128, 128, 0.35);
          padding-bottom: 1px;
        }
    """.trimIndent()

    /**
     * Produces a self-contained XHTML document styled with the exact EPUB stylesheet
     * plus optional reader theme colors for the built-in WebView previewer.
     */
    fun buildPreviewHtml(
        bookTitle: String,
        pageNumber: Int,
        text: String,
        xmlLang: String,
        backgroundHex: String,
        textHex: String,
        mutedHex: String,
        borderHex: String,
        fontSizePx: Int = 17,
        fontFamilyCss: String = "\"BundledNotoTamil\", \"Noto Sans Tamil\", \"Plus Jakarta Sans\", sans-serif",
        lineHeight: Float = 1.65f,
        chapterHeading: String = "Page $pageNumber",
    ): String {
        val bodyHtml = formatParagraphs(text)
        val baseCss = buildStylesheet()
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$xmlLang" lang="$xmlLang">
            <head>
              <meta charset="UTF-8"/>
              <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=yes"/>
              <title>${escapeXml(bookTitle)} — ${escapeXml(chapterHeading)}</title>
              <style>
                @font-face {
                  font-family: "BundledNotoTamil";
                  src: url("file:///android_res/font/noto_sans_tamil.ttf") format("truetype");
                  font-weight: 400;
                  font-style: normal;
                }
                @font-face {
                  font-family: "BundledPlayfair";
                  src: url("file:///android_res/font/playfair_display.ttf") format("truetype");
                  font-weight: 400;
                  font-style: normal;
                }
                @font-face {
                  font-family: "BundledJakarta";
                  src: url("file:///android_res/font/plus_jakarta_sans.ttf") format("truetype");
                  font-weight: 400;
                  font-style: normal;
                }
                $baseCss
                html, body {
                  background-color: $backgroundHex;
                  color: $textHex;
                  font-family: $fontFamilyCss;
                  font-size: ${fontSizePx}px;
                  line-height: $lineHeight;
                  -webkit-font-smoothing: antialiased;
                }
                body {
                  padding: 20px 22px 48px 22px;
                  max-width: 700px;
                  margin: 0 auto;
                }
                .page-marker {
                  color: $mutedHex;
                  border-bottom-color: $borderHex;
                }
                .empty-page {
                  color: $mutedHex;
                }
              </style>
            </head>
            <body>
              <section id="page-$pageNumber">
                <div class="page-marker">${escapeXml(chapterHeading)}</div>
                $bodyHtml
              </section>
            </body>
            </html>
        """.trimIndent()
    }

    fun buildPageXhtml(
        bookTitle: String,
        pageNumber: Int,
        text: String,
        xmlLang: String,
    ): String {
        val bodyHtml = formatParagraphs(text)
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="$xmlLang" lang="$xmlLang">
            <head>
              <meta charset="UTF-8"/>
              <title>${escapeXml(bookTitle)} — Page $pageNumber</title>
              <link rel="stylesheet" type="text/css" href="style.css"/>
            </head>
            <body>
              <section epub:type="chapter" id="page-$pageNumber">
                <div class="page-marker">Page $pageNumber</div>
                $bodyHtml
              </section>
            </body>
            </html>
        """.trimIndent()
    }

    private fun buildNavXhtml(
        bookTitle: String,
        pages: List<PageOcrResult>,
        xmlLang: String,
        pageFileName: (Int) -> String,
    ): String {
        val items = pages.mapIndexed { index, page ->
            val fileName = pageFileName(index)
            """      <li><a href="$fileName">Page ${page.pageNumber}</a></li>"""
        }.joinToString("\n")

        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="$xmlLang" lang="$xmlLang">
            <head>
              <meta charset="UTF-8"/>
              <title>${escapeXml(bookTitle)}</title>
              <link rel="stylesheet" type="text/css" href="style.css"/>
            </head>
            <body>
              <nav epub:type="toc" id="toc">
                <h1>${escapeXml(bookTitle)}</h1>
                <ol>
            $items
                </ol>
              </nav>
            </body>
            </html>
        """.trimIndent()
    }

    private fun buildContentOpf(
        bookId: String,
        title: String,
        author: String,
        xmlLang: String,
        modifiedTimestamp: String,
        pageCount: Int,
        pageFileName: (Int) -> String,
    ): String {
        val manifestItems = buildString {
            appendLine("""    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
            appendLine("""    <item id="style" href="style.css" media-type="text/css"/>""")
            for (index in 0 until pageCount) {
                val idNum = index + 1
                val fileName = pageFileName(index)
                appendLine("""    <item id="page_$idNum" href="$fileName" media-type="application/xhtml+xml"/>""")
            }
        }.trimEnd()

        val spineItems = (1..pageCount).joinToString("\n") { i ->
            """    <itemref idref="page_$i"/>"""
        }

        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" unique-identifier="book-id" version="3.0" xml:lang="$xmlLang">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="book-id">$bookId</dc:identifier>
                <dc:title>${escapeXml(title)}</dc:title>
                <dc:creator>${escapeXml(author)}</dc:creator>
                <dc:language>$xmlLang</dc:language>
                <meta property="dcterms:modified">$modifiedTimestamp</meta>
              </metadata>
              <manifest>
            $manifestItems
              </manifest>
              <spine>
            $spineItems
              </spine>
            </package>
        """.trimIndent()
    }

    private fun formatParagraphs(rawText: String): String {
        val normalized = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()

        if (normalized.isEmpty()) {
            return """<p class="empty-page">[No text recognized on this page]</p>"""
        }

        val paragraphs = normalized
            .split(Regex("\n\\s*\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return paragraphs.joinToString("\n    ") { block ->
            val lines = block.split("\n").joinToString("<br/>\n      ") { line ->
                escapeXml(stripInvalidXmlChars(line.trim()))
            }
            "<p>$lines</p>"
        }
    }

    private fun stripInvalidXmlChars(input: String): String =
        buildString(input.length) {
            for (ch in input) {
                val valid = ch == '\t' || ch == '\n' || ch == '\r' ||
                    (ch.code in 0x20..0xD7FF) || (ch.code in 0xE000..0xFFFD)
                if (valid) append(ch)
            }
        }

    private fun escapeXml(input: String): String =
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

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.', ' ')
            .take(80)
        return cleaned.ifEmpty { "converted_book" }
    }

    private fun formatIsoUtcNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    companion object {
        const val MIMETYPE_CONTENT = "application/epub+zip"
        const val EPUB_MIME_TYPE = "application/epub+zip"
    }
}
