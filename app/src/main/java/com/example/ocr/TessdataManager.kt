package com.example.ocr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class TessdataStatus(
    val hasTamil: Boolean = false,
    val hasEnglish: Boolean = false,
    val installedModels: List<String> = emptyList(),
    val dataDirectoryPath: String = "",
)

/**
 * Copies bundled assets/tessdata/ files into context.filesDir/tessdata/ on first launch
 * and allows users to manually import additional .traineddata files via SAF.
 */
class TessdataManager(private val context: Context) {

    val baseDataPath: File
        get() = context.filesDir

    val tessdataDir: File
        get() = File(baseDataPath, TESSDATA_FOLDER_NAME)

    suspend fun ensureBundledTessdataCopied(): TessdataStatus = withContext(Dispatchers.IO) {
        if (!tessdataDir.exists()) {
            tessdataDir.mkdirs()
        }

        val assetFiles = try {
            context.assets.list(TESSDATA_FOLDER_NAME).orEmpty()
                .filter { it.endsWith(TRAINEDDATA_EXTENSION, ignoreCase = true) }
        } catch (_: IOException) {
            emptyList()
        }

        for (fileName in assetFiles) {
            val safeName = sanitizeFileName(fileName) ?: continue
            val destFile = File(tessdataDir, safeName)
            if (destFile.exists() && destFile.length() > MIN_MODEL_BYTES) {
                continue
            }
            val tempFile = File(tessdataDir, "$safeName.part")
            try {
                context.assets.open("$TESSDATA_FOLDER_NAME/$fileName").use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                }
                if (tempFile.length() > 0L) {
                    if (destFile.exists()) destFile.delete()
                    tempFile.renameTo(destFile)
                } else {
                    tempFile.delete()
                }
            } catch (_: IOException) {
                tempFile.delete()
            }
        }

        getStatus()
    }

    suspend fun importTrainedData(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri)
                ?: throw IOException("Could not determine the selected file name.")
            val safeName = sanitizeFileName(rawName)
                ?: throw IllegalArgumentException("Invalid file name.")
            if (!safeName.endsWith(TRAINEDDATA_EXTENSION, ignoreCase = true)) {
                throw IllegalArgumentException(
                    "Please choose a Tesseract .traineddata file (for example, tam.traineddata or eng.traineddata)."
                )
            }

            if (!tessdataDir.exists()) {
                tessdataDir.mkdirs()
            }

            val destFile = File(tessdataDir, safeName.lowercase())
            val tempFile = File(tessdataDir, "${destFile.name}.part")

            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: throw IOException("Unable to open the selected file.")

            if (tempFile.length() < MIN_MODEL_BYTES) {
                tempFile.delete()
                throw IOException("Selected file is too small to be a valid Tesseract model.")
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.delete()
                throw IOException("Failed to save ${destFile.name} into app storage.")
            }

            destFile.name
        }
    }

    fun getStatus(): TessdataStatus {
        val models = tessdataDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(TRAINEDDATA_EXTENSION, ignoreCase = true) && it.length() >= MIN_MODEL_BYTES }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()

        return TessdataStatus(
            hasTamil = models.any { it.equals("tam.traineddata", ignoreCase = true) },
            hasEnglish = models.any { it.equals("eng.traineddata", ignoreCase = true) },
            installedModels = models,
            dataDirectoryPath = tessdataDir.absolutePath,
        )
    }

    fun missingFilesFor(language: OcrLanguage): List<String> {
        val installed = getStatus().installedModels.map { it.lowercase() }.toSet()
        return language.requiredTrainedDataFiles.filter { it.lowercase() !in installed }
    }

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

    private fun sanitizeFileName(name: String): String? {
        val baseName = File(name).name.trim()
        if (baseName.isEmpty() || baseName.contains("..")) return null
        val cleaned = baseName.replace(Regex("[^A-Za-z0-9._+-]"), "_")
        return cleaned.ifEmpty { null }
    }

    companion object {
        const val TESSDATA_FOLDER_NAME = "tessdata"
        private const val TRAINEDDATA_EXTENSION = ".traineddata"
        private const val MIN_MODEL_BYTES = 50_000L
    }
}
