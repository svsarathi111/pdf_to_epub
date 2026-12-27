package com.example.export

import android.annotation.SuppressLint
import android.content.Context
import android.print.PdfPrintHelper
import android.print.PrintAttributes
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.epub.EpubBuilder
import com.example.epub.LoadedEpubBook
import com.example.ocr.StructureDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ExportedDocument(
    val file: File,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
)

/**
 * Offline EPUB-to-PDF exporter powered by Android's native WebView print pipeline.
 * Preserves complex Tamil ligatures, bundled `@font-face` fonts, and the exact EPUB
 * `style.css` hierarchy (`<h1>`, `<h2>`, `<ul><li>`, `<ol><li>`, `<p>`).
 */
class EpubToPdfExporter(private val context: Context) {

    private val epubBuilder = EpubBuilder()

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun export(book: LoadedEpubBook): ExportedDocument {
        val outputDir = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }
        val safeBase = sanitizeFileName(book.title)
        val fileName = "${safeBase}.pdf"
        val outputFile = File(outputDir, fileName)

        val fullHtml = withContext(Dispatchers.Default) {
            buildFullBookHtml(book)
        }

        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val webView = WebView(context).apply {
                    settings.apply {
                        javaScriptEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        defaultTextEncodingName = "UTF-8"
                    }
                }

                fun cleanup() {
                    try {
                        webView.stopLoading()
                        webView.destroy()
                    } catch (_: Throwable) {
                        // Ignore WebView cleanup errors
                    }
                }

                continuation.invokeOnCancellation {
                    webView.post { cleanup() }
                }

                webView.webViewClient = object : WebViewClient() {
                    private var printStarted = false

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (printStarted || view == null) return
                        printStarted = true

                        // Give WebView a brief frame to finish font shaping before layout/print.
                        view.postDelayed({
                            if (!continuation.isActive) {
                                cleanup()
                                return@postDelayed
                            }
                            val attributes = PrintAttributes.Builder()
                                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                                .setResolution(PrintAttributes.Resolution("epub_pdf", "PDF", 300, 300))
                                .setMinMargins(PrintAttributes.Margins(450, 450, 450, 450))
                                .build()

                            val adapter = view.createPrintDocumentAdapter(safeBase)
                            PdfPrintHelper(attributes).printToFile(
                                printAdapter = adapter,
                                outputFile = outputFile,
                                onSuccess = {
                                    cleanup()
                                    if (continuation.isActive) continuation.resume(Unit)
                                },
                                onError = { error ->
                                    cleanup()
                                    if (continuation.isActive) continuation.resumeWithException(error)
                                },
                            )
                        }, 180L)
                    }
                }

                webView.loadDataWithBaseURL(
                    "file:///android_res/",
                    fullHtml,
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        }

        return ExportedDocument(
            file = outputFile,
            fileName = fileName,
            mimeType = MIME_PDF,
            fileSizeBytes = outputFile.length(),
        )
    }

    private fun buildFullBookHtml(book: LoadedEpubBook): String {
        val baseCss = epubBuilder.buildStylesheet()
        val xmlLang = book.language.xmlLang

        val sections = book.chapters.mapIndexed { index, chapter ->
            val chapterHtml = chapter.bodyHtml?.takeIf { it.isNotBlank() }
                ?: chapter.text
                    .split(Regex("\n\\s*\n+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n") { para ->
                        "<p>${StructureDetector.escapeXml(StructureDetector.stripInvalidXmlChars(para))}</p>"
                    }

            val pageBreakClass = if (index == 0) "chapter first-chapter" else "chapter"
            """
                <section class="$pageBreakClass">
                  <div class="page-marker">Page ${chapter.pageNumber}</div>
                  $chapterHtml
                </section>
            """.trimIndent()
        }.joinToString("\n")

        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$xmlLang" lang="$xmlLang">
            <head>
              <meta charset="UTF-8"/>
              <title>${StructureDetector.escapeXml(book.title)}</title>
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
                $baseCss
                html, body {
                  background: #ffffff;
                  color: #1c1b19;
                  font-family: "BundledNotoTamil", "Noto Sans Tamil", "Noto Serif Tamil", "Latha", "Nirmala UI", "Georgia", serif;
                  font-size: 11.5pt;
                  line-height: 1.65;
                  margin: 0;
                  padding: 0;
                }
                .chapter {
                  page-break-before: always;
                  break-before: page;
                }
                .first-chapter {
                  page-break-before: auto;
                  break-before: auto;
                }
                .book-title-page {
                  text-align: center;
                  padding-top: 28%;
                  page-break-after: always;
                  break-after: page;
                }
                .book-title-page h1 {
                  font-family: "BundledPlayfair", "BundledNotoTamil", Georgia, serif;
                  font-size: 2.1em;
                  margin-bottom: 0.4em;
                }
                .book-title-page .author {
                  font-size: 1.1em;
                  color: #5d5953;
                  text-align: center;
                }
              </style>
            </head>
            <body>
              <div class="book-title-page">
                <h1>${StructureDetector.escapeXml(book.title)}</h1>
                <p class="author">${StructureDetector.escapeXml(book.author)}</p>
              </div>
              $sections
            </body>
            </html>
        """.trimIndent()
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.', ' ')
            .take(80)
            .ifEmpty { "exported_book" }

    companion object {
        const val MIME_PDF = "application/pdf"
    }
}
