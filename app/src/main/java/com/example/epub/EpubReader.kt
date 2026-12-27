package com.example.epub

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.example.ocr.OcrLanguage
import com.example.ocr.StructureDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipInputStream

data class EpubChapter(
    val pageNumber: Int,
    val title: String,
    val text: String,
    val bodyHtml: String? = null,
)

data class LoadedEpubBook(
    val title: String,
    val author: String,
    val language: OcrLanguage,
    val fileName: String,
    val chapters: List<EpubChapter>,
)

/**
 * Pure Kotlin EPUB archive reader using [ZipInputStream] and [XmlPullParser].
 * Includes zip-bomb size/entry guards and safe HTML-to-text extraction for untrusted external files.
 */
class EpubReader(private val context: Context) {

    suspend fun readFromUri(uri: Uri): LoadedEpubBook = withContext(Dispatchers.IO) {
        val fileName = resolveDisplayName(uri) ?: "Book.epub"
        val entries = mutableMapOf<String, ByteArray>()
        var totalBytesRead = 0L
        var entryCount = 0

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open the selected EPUB file.")

        inputStream.use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }

                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        throw IOException("EPUB contains too many entries to open safely.")
                    }

                    val normalizedPath = normalizeZipPath(entry.name)
                    if (normalizedPath != null && isTextRelevantEntry(normalizedPath)) {
                        val out = ByteArrayOutputStream()
                        var entryBytes = 0L
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            totalBytesRead += read
                            if (entryBytes > MAX_SINGLE_ENTRY_BYTES || totalBytesRead > MAX_TOTAL_BYTES) {
                                throw IOException("EPUB text content exceeds safe memory limits.")
                            }
                            out.write(buffer, 0, read)
                        }
                        entries[normalizedPath] = out.toByteArray()
                    }
                    zip.closeEntry()
                }
            }
        }

        if (entries.isEmpty()) {
            throw IOException("Selected file does not appear to be a valid EPUB archive.")
        }

        // 1. Locate OPF path from META-INF/container.xml
        val containerBytes = findEntryIgnoreCase(entries, "META-INF/container.xml")
        val opfPath = containerBytes?.let { parseContainerOpfPath(it.toString(Charsets.UTF_8)) }
            ?: entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }

        val opfBytes = opfPath?.let { findEntryIgnoreCase(entries, it) }
        val opfDir = opfPath?.substringBeforeLast('/', missingDelimiterValue = "") ?: ""

        var title = fileName.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "EPUB Book" }
        var author = "Unknown Author"
        var language = OcrLanguage.ENGLISH
        val orderedChapterPaths = mutableListOf<String>()

        if (opfBytes != null) {
            val parsedOpf = parseOpfPackage(opfBytes.toString(Charsets.UTF_8), opfDir)
            if (!parsedOpf.title.isNullOrBlank()) title = parsedOpf.title
            if (!parsedOpf.author.isNullOrBlank()) author = parsedOpf.author
            parsedOpf.languageCode?.let { langCode ->
                val lower = langCode.lowercase(Locale.ROOT)
                language = when {
                    lower.startsWith("ta") -> OcrLanguage.TAMIL
                    lower.startsWith("en") -> OcrLanguage.ENGLISH
                    else -> OcrLanguage.ENGLISH
                }
            }
            orderedChapterPaths.addAll(parsedOpf.spinePaths)
        }

        // Fallback for non-standard EPUBs without a valid OPF spine.
        if (orderedChapterPaths.isEmpty()) {
            orderedChapterPaths.addAll(
                entries.keys
                    .filter { isHtmlEntry(it) && !it.contains("nav", ignoreCase = true) }
                    .sortedWith(NATURAL_PATH_COMPARATOR)
            )
        } else {
            // Fix previously saved EPUBs whose OPF spine was accidentally sorted alphabetically (1, 10, 100, 2...).
            val naturallySorted = orderedChapterPaths.sortedWith(NATURAL_PATH_COMPARATOR)
            val looksLexSorted = orderedChapterPaths == orderedChapterPaths.sorted() &&
                orderedChapterPaths != naturallySorted
            val allLookNumbered = orderedChapterPaths.all { path ->
                val baseName = path.substringAfterLast('/').substringBeforeLast('.')
                NUMBERED_PAGE_PATTERN.matches(baseName)
            }
            if (looksLexSorted && allLookNumbered) {
                orderedChapterPaths.clear()
                orderedChapterPaths.addAll(naturallySorted)
            }
        }

        val chapters = mutableListOf<EpubChapter>()
        orderedChapterPaths.forEachIndexed { index, path ->
            val htmlBytes = findEntryIgnoreCase(entries, path) ?: return@forEachIndexed
            val rawHtml = htmlBytes.toString(Charsets.UTF_8)
            val parsed = extractReadableChapter(rawHtml, fallbackIndex = index + 1)
            if (parsed.text.isNotBlank() || orderedChapterPaths.size == 1) {
                val sanitizedHtml = StructureDetector.sanitizeSemanticHtml(rawHtml).ifBlank { null }
                chapters.add(
                    EpubChapter(
                        pageNumber = chapters.size + 1,
                        title = parsed.title,
                        text = parsed.text.ifBlank { "[No readable text in this section]" },
                        bodyHtml = sanitizedHtml,
                    )
                )
            }
        }

        if (chapters.isEmpty()) {
            throw IOException("No readable chapters were found inside this EPUB file.")
        }

        LoadedEpubBook(
            title = title,
            author = author,
            language = language,
            fileName = fileName,
            chapters = chapters,
        )
    }

    private data class ParsedOpf(
        val title: String?,
        val author: String?,
        val languageCode: String?,
        val spinePaths: List<String>,
    )

    private fun parseContainerOpfPath(xml: String): String? {
        return try {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(StringReader(stripBom(xml)))
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                val localName = parser.name?.substringAfter(':').orEmpty()
                if (event == XmlPullParser.START_TAG && localName.equals("rootfile", ignoreCase = true)) {
                    val fullPath = parser.getAttributeValue(null, "full-path")
                    if (!fullPath.isNullOrBlank()) {
                        return normalizeZipPath(fullPath)
                    }
                }
                event = parser.next()
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseOpfPackage(xml: String, opfDir: String): ParsedOpf {
        var title: String? = null
        var author: String? = null
        var language: String? = null
        val manifest = mutableMapOf<String, Pair<String, String>>() // id -> (resolvedPath, properties)
        val spineIds = mutableListOf<String>()

        try {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(StringReader(stripBom(xml)))
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val localName = parser.name?.substringAfter(':')?.lowercase(Locale.ROOT).orEmpty()
                    when (localName) {
                        "title" -> if (title == null) title = parser.nextText()?.trim()
                        "creator" -> if (author == null) author = parser.nextText()?.trim()
                        "language" -> if (language == null) language = parser.nextText()?.trim()
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val href = parser.getAttributeValue(null, "href")
                            val mediaType = parser.getAttributeValue(null, "media-type").orEmpty()
                            val properties = parser.getAttributeValue(null, "properties").orEmpty()
                            if (!id.isNullOrBlank() && !href.isNullOrBlank() &&
                                (mediaType.contains("html", ignoreCase = true) || isHtmlEntry(href))
                            ) {
                                val decodedHref = Uri.decode(href.substringBefore('#'))
                                val combined = if (opfDir.isEmpty()) decodedHref else "$opfDir/$decodedHref"
                                normalizeZipPath(combined)?.let { resolved ->
                                    manifest[id] = resolved to properties
                                }
                            }
                        }
                        "itemref" -> {
                            val idRef = parser.getAttributeValue(null, "idref")
                            if (!idRef.isNullOrBlank()) {
                                spineIds.add(idRef)
                            }
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            // Return whatever metadata we successfully collected.
        }

        val spinePaths = spineIds.mapNotNull { id ->
            val pair = manifest[id] ?: return@mapNotNull null
            val (path, props) = pair
            // Skip pure TOC nav docs when actual content chapters exist
            if (props.contains("nav", ignoreCase = true) && spineIds.size > 1) null else path
        }

        return ParsedOpf(
            title = title,
            author = author,
            languageCode = language,
            spinePaths = spinePaths,
        )
    }

    private data class ChapterContent(
        val title: String,
        val text: String,
    )

    private fun extractReadableChapter(rawHtml: String, fallbackIndex: Int): ChapterContent {
        val cleaned = rawHtml
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), "")
            .replace(Regex("(?is)<head[^>]*>.*?</head>"), "")
            .replace(Regex("(?is)<!--.*?-->"), "")

        val headingMatch = Regex("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>").find(cleaned)
        val extractedHeading = headingMatch?.groupValues?.getOrNull(1)
            ?.let { stripTags(it) }
            ?.let { decodeHtmlEntities(it) }
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= 60 }

        val titleMatch = Regex("(?is)<title[^>]*>(.*?)</title>").find(rawHtml)
        val htmlTitle = titleMatch?.groupValues?.getOrNull(1)
            ?.let { decodeHtmlEntities(stripTags(it)).trim() }
            ?.takeIf { it.isNotEmpty() && it.length <= 60 }

        val bodySlice = Regex("(?is)<body[^>]*>(.*?)</body>").find(cleaned)?.groupValues?.getOrNull(1) ?: cleaned

        // Preserve paragraph and line breaks from common EPUB block tags.
        val withBreaks = bodySlice
            .replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</(p|div|h1|h2|h3|h4|h5|h6|li|blockquote|section|tr)>"), "\n\n")
            .replace(Regex("(?is)<(p|div|h1|h2|h3|h4|h5|h6|li|blockquote)[^>]*>"), "")

        val plain = decodeHtmlEntities(stripTags(withBreaks))
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { it.replace(Regex("[ \t]+"), " ").trim() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        val chapterTitle = extractedHeading ?: htmlTitle ?: "Page $fallbackIndex"
        return ChapterContent(title = chapterTitle, text = plain)
    }

    private fun stripTags(input: String): String =
        input.replace(Regex("<[^>]+>"), "")

    private fun decodeHtmlEntities(input: String): String {
        val namedDecoded = input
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

        val decimalDecoded = Regex("&#(\\d+);").replace(namedDecoded) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else match.value
        }

        return Regex("&#[xX]([0-9a-fA-F]+);").replace(decimalDecoded) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else match.value
        }
    }

    private fun findEntryIgnoreCase(map: Map<String, ByteArray>, path: String): ByteArray? {
        map[path]?.let { return it }
        return map.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }?.value
    }

    private fun isTextRelevantEntry(path: String): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        return lower == "meta-inf/container.xml" ||
            lower.endsWith(".opf") ||
            lower.endsWith(".xhtml") ||
            lower.endsWith(".html") ||
            lower.endsWith(".htm")
    }

    private fun isHtmlEntry(path: String): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        return lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm")
    }

    private fun normalizeZipPath(raw: String): String? {
        val segments = raw.replace('\\', '/').split('/')
        val resolved = ArrayDeque<String>()
        for (segment in segments) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (resolved.isNotEmpty()) resolved.removeLast() else return null
                else -> resolved.addLast(segment)
            }
        }
        return resolved.joinToString("/").ifEmpty { null }
    }

    private fun stripBom(input: String): String =
        if (input.startsWith('\uFEFF')) input.substring(1) else input

    private fun resolveDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        private const val MAX_ZIP_ENTRIES = 1_500
        private const val MAX_SINGLE_ENTRY_BYTES = 5L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 30L * 1024L * 1024L

        private val NUMBERED_PAGE_PATTERN = Regex("""^[A-Za-z_-]*\d+$""")
        private val NATURAL_TOKEN_PATTERN = Regex("""\d+|\D+""")

        /**
         * Compares paths naturally so `page_2.xhtml` < `page_10.xhtml` < `page_100.xhtml`.
         */
        val NATURAL_PATH_COMPARATOR: Comparator<String> = Comparator { a, b ->
            val tokensA = NATURAL_TOKEN_PATTERN.findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
            val tokensB = NATURAL_TOKEN_PATTERN.findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
            val minSize = minOf(tokensA.size, tokensB.size)
            for (i in 0 until minSize) {
                val ta = tokensA[i]
                val tb = tokensB[i]
                if (ta == tb) continue
                val bothDigits = ta.first().isDigit() && tb.first().isDigit()
                val cmp = if (bothDigits) {
                    val trimmedA = ta.trimStart('0').ifEmpty { "0" }
                    val trimmedB = tb.trimStart('0').ifEmpty { "0" }
                    if (trimmedA.length != trimmedB.length) {
                        trimmedA.length.compareTo(trimmedB.length)
                    } else {
                        trimmedA.compareTo(trimmedB)
                    }
                } else {
                    ta.compareTo(tb)
                }
                if (cmp != 0) return@Comparator cmp
            }
            tokensA.size.compareTo(tokensB.size)
        }
    }
}
