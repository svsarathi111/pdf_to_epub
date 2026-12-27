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
 * Lazily initializes TessBaseAPI using OEM_LSTM_ONLY for the selected language code.
 */
class TesseractOcrEngine(
    private val tessdataManager: TessdataManager,
) : PageOcrEngine {

    private val mutex = Mutex()
    private var tessApi: TessBaseAPI? = null
    private var initializedLanguageCode: String? = null

    override suspend fun extractText(bitmap: Bitmap, language: OcrLanguage): String =
        withContext(Dispatchers.IO) {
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
                val extracted = try {
                    api.utF8Text.orEmpty().trim()
                } finally {
                    api.clear()
                }
                extracted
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
