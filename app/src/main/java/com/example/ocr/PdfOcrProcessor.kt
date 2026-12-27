package com.example.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfMetadata(
    val uri: Uri,
    val displayName: String,
    val suggestedTitle: String,
    val pageCount: Int,
    val fileSizeBytes: Long,
)

data class PageOcrResult(
    val pageNumber: Int,
    val text: String,
    val structuredHtml: String? = null,
    val headings: List<DetectedHeading> = emptyList(),
)

/**
 * Inspects PDFs and renders each page at high resolution (~2.5x scale on a white canvas)
 * before delegating OCR to the active [PageOcrEngine]. Bitmaps are recycled immediately after OCR
 * to avoid OutOfMemoryError on large books.
 */
class PdfOcrProcessor(private val context: Context) {

    suspend fun inspectPdf(uri: Uri): PdfMetadata = withContext(Dispatchers.IO) {
        val (displayName, sizeBytes) = queryDocumentInfo(uri)
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Unable to open the selected PDF file.")

        val pageCount = descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        }

        if (pageCount <= 0) {
            throw IOException("The selected PDF has no readable pages.")
        }

        val suggestedTitle = displayName
            .substringBeforeLast('.')
            .replace(Regex("[_-]+"), " ")
            .trim()
            .ifEmpty { "Converted Book" }

        PdfMetadata(
            uri = uri,
            displayName = displayName,
            suggestedTitle = suggestedTitle,
            pageCount = pageCount,
            fileSizeBytes = sizeBytes,
        )
    }

    suspend fun processPages(
        pdfUri: Uri,
        startPageInclusive: Int,
        endPageInclusive: Int,
        language: OcrLanguage,
        detectStructure: Boolean,
        engine: PageOcrEngine,
        onProgress: suspend (completedCount: Int, totalCount: Int, pageResult: PageOcrResult) -> Unit,
    ): List<PageOcrResult> = withContext(Dispatchers.IO) {
        val descriptor = context.contentResolver.openFileDescriptor(pdfUri, "r")
            ?: throw IOException("Unable to reopen the selected PDF file.")

        val results = mutableListOf<PageOcrResult>()

        descriptor.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val safeStart = startPageInclusive.coerceIn(1, renderer.pageCount)
                val safeEnd = endPageInclusive.coerceIn(safeStart, renderer.pageCount)
                val totalToProcess = (safeEnd - safeStart) + 1

                for (pageNumber in safeStart..safeEnd) {
                    currentCoroutineContext().ensureActive()

                    val bitmap = renderPageToWhiteBitmap(renderer, pageNumber - 1)
                    val pageContent = try {
                        engine.extractPage(bitmap, language, detectStructure)
                    } finally {
                        if (!bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }

                    currentCoroutineContext().ensureActive()

                    val pageResult = PageOcrResult(
                        pageNumber = pageNumber,
                        text = pageContent.plainText,
                        structuredHtml = pageContent.structuredHtml,
                        headings = pageContent.headings,
                    )
                    results.add(pageResult)
                    onProgress(results.size, totalToProcess, pageResult)
                }
            }
        }

        results
    }

    private fun renderPageToWhiteBitmap(renderer: PdfRenderer, pageIndex: Int): Bitmap {
        renderer.openPage(pageIndex).use { page ->
            // Render at least 2.2x (~250-300 DPI equivalent for standard PDFs) while capping max dimension
            // so unusually large poster pages don't trigger OOM on mobile devices.
            val targetScale = DEFAULT_RENDER_SCALE
            val maxDim = max(page.width, page.height).coerceAtLeast(1)
            val clampedScale = min(targetScale, MAX_BITMAP_DIMENSION_PX.toFloat() / maxDim.toFloat())
                .coerceAtLeast(MIN_RENDER_SCALE)

            val bitmapWidth = (page.width * clampedScale).roundToInt().coerceAtLeast(1)
            val bitmapHeight = (page.height * clampedScale).roundToInt().coerceAtLeast(1)

            val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            // Solid white background prevents transparent PDF pages from rendering black.
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            return bitmap
        }
    }

    private fun queryDocumentInfo(uri: Uri): Pair<String, Long> {
        var name = "Document.pdf"
        var size = -1L
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex)
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        return name to size
    }

    companion object {
        private const val DEFAULT_RENDER_SCALE = 2.5f
        private const val MIN_RENDER_SCALE = 1.0f
        private const val MAX_BITMAP_DIMENSION_PX = 2600
    }
}
