package com.example.ocr

import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 100% offline OCR engine backed by Tesseract4Android with zero network calls.
 * When `detectStructure == true`, iterates line-by-line via `ResultIterator` at
 * `RIL_TEXTLINE` to classify headings (`<h1>`, `<h2>`), bullet lists, and English/Tamil
 * numbered lists from bounding-box metrics.
 */
class TesseractOcrEngine(
    private val tessdataManager: TessdataManager,
) : PageOcrEngine {

    private val mutex = Mutex()
    private var tessApi: TessBaseAPI? = null
    private var initializedLanguageCode: String? = null

    override suspend fun extractText(bitmap: Bitmap, language: OcrLanguage): String =
        extractPage(bitmap, language, detectStructure = false).plainText

    override suspend fun extractPage(
        bitmap: Bitmap,
        language: OcrLanguage,
        detectStructure: Boolean,
    ): ExtractedPageContent = withContext(Dispatchers.IO) {
        mutex.withLock {
            tessdataManager.ensureBundledTessdataCopied()

            val missing = tessdataManager.missingFilesFor(language)
            if (missing.isNotEmpty()) {
                throw IOException(
                    "Missing offline model file(s): ${missing.joinToString(", ")}. " +
                        "Import them using the \"Import .traineddata\" button or switch to Online AI mode."
                )
            }

            val api = ensureInitialized(language)
            api.setImage(bitmap)

            try {
                if (!detectStructure) {
                    val plain = api.utF8Text.orEmpty().trim()
                    return@withLock ExtractedPageContent(
                        plainText = plain,
                        structuredHtml = null,
                        headings = emptyList(),
                    )
                }

                // Trigger recognition before iterating layout lines.
                api.getHOCRText(0)
                val iterator = api.resultIterator
                val collectedLines = mutableListOf<OcrLine>()

                if (iterator != null) {
                    try {
                        iterator.begin()
                        val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                        do {
                            val lineText = iterator.getUTF8Text(level).orEmpty().trim()
                            if (lineText.isNotEmpty()) {
                                val rect = iterator.getBoundingRect(level)
                                if (rect != null) {
                                    collectedLines.add(
                                        OcrLine(
                                            text = lineText,
                                            top = rect.top,
                                            bottom = rect.bottom,
                                            left = rect.left,
                                            right = rect.right,
                                        )
                                    )
                                }
                            }
                        } while (iterator.next(level))
                    } finally {
                        try {
                            iterator.delete()
                        } catch (_: Throwable) {
                            // Ignore native iterator cleanup errors
                        }
                    }
                }

                if (collectedLines.isEmpty()) {
                    val fallback = api.utF8Text.orEmpty().trim()
                    return@withLock ExtractedPageContent(
                        plainText = fallback,
                        structuredHtml = null,
                        headings = emptyList(),
                    )
                }

                val blocks = StructureDetector.classifyLines(
                    rawLines = collectedLines,
                    pageHeight = bitmap.height,
                )
                val plainText = StructureDetector.blocksToPlainText(blocks)
                val html = StructureDetector.blocksToBodyHtml(blocks)
                val headings = StructureDetector.extractHeadings(blocks)

                ExtractedPageContent(
                    plainText = plainText,
                    structuredHtml = html,
                    headings = headings,
                )
            } finally {
                api.clear()
            }
        }
    }

    override suspend fun release() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                releaseInternal()
            }
        }
    }

    private fun ensureInitialized(language: OcrLanguage): TessBaseAPI {
        val current = tessApi
        if (current != null && initializedLanguageCode == language.code) {
            return current
        }

        releaseInternal()

        val api = TessBaseAPI()
        val dataPath = tessdataManager.baseDataPath.absolutePath
        val success = try {
            api.init(dataPath, language.code, TessBaseAPI.OEM_LSTM_ONLY)
        } catch (t: Throwable) {
            try {
                api.recycle()
            } catch (_: Throwable) {
                // Ignore cleanup failure after failed init
            }
            throw IOException("Failed to initialize Tesseract (${language.code}): ${t.message}", t)
        }

        if (!success) {
            try {
                api.recycle()
            } catch (_: Throwable) {
                // Ignore cleanup failure
            }
            throw IOException(
                "Tesseract failed to initialize for language '${language.code}'. " +
                    "Verify the traineddata file in ${tessdataManager.tessdataDir.absolutePath} is valid."
            )
        }

        api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
        tessApi = api
        initializedLanguageCode = language.code
        return api
    }

    private fun releaseInternal() {
        tessApi?.let {
            try {
                it.recycle()
            } catch (_: Throwable) {
                // Ignore native cleanup errors on shutdown
            }
        }
        tessApi = null
        initializedLanguageCode = null
    }
}
