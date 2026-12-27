package com.example.ocr

import android.graphics.Bitmap

enum class OcrEngineMode(val id: String) {
    OFFLINE_TESSERACT("offline_tesseract"),
    ONLINE_AI("online_ai"),
    ;

    companion object {
        fun fromId(id: String?): OcrEngineMode =
            entries.firstOrNull { it.id == id } ?: OFFLINE_TESSERACT
    }
}

enum class OcrLanguage(
    val code: String,
    val xmlLang: String,
    val requiredTrainedDataFiles: List<String>,
) {
    TAMIL(
        code = "tam",
        xmlLang = "ta",
        requiredTrainedDataFiles = listOf("tam.traineddata"),
    ),
    ENGLISH(
        code = "eng",
        xmlLang = "en",
        requiredTrainedDataFiles = listOf("eng.traineddata"),
    ),
    BILINGUAL(
        code = "tam+eng",
        xmlLang = "ta",
        requiredTrainedDataFiles = listOf("tam.traineddata", "eng.traineddata"),
    ),
    ;

    companion object {
        fun fromCode(code: String?): OcrLanguage =
            entries.firstOrNull { it.code == code } ?: TAMIL
    }
}

/**
 * Modular contract for converting a rendered PDF page Bitmap into UTF-8 text.
 * Implementations can run locally on-device (Tesseract) or remotely via HTTP API.
 */
interface PageOcrEngine {
    suspend fun extractText(bitmap: Bitmap, language: OcrLanguage): String
    suspend fun release() {}
}
