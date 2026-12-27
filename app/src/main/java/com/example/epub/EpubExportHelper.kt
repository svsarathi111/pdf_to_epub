package com.example.epub

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Handles saving generated EPUB files to the public Downloads folder via MediaStore
 * and launching the system Share / Open sheet via FileProvider.
 */
object EpubExportHelper {

    suspend fun saveToDownloads(context: Context, epub: GeneratedEpub): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, epub.fileName)
                        put(MediaStore.Downloads.MIME_TYPE, EpubBuilder.EPUB_MIME_TYPE)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }

                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("Could not create entry in Downloads folder.")

                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            epub.file.inputStream().use { input ->
                                input.copyTo(out)
                            }
                        } ?: throw IOException("Unable to open output stream in Downloads.")

                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        epub.fileName
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val downloadsDir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS
                    )
                    if (!downloadsDir.exists()) {
                        downloadsDir.mkdirs()
                    }
                    var target = File(downloadsDir, epub.fileName)
                    if (target.exists()) {
                        val base = epub.fileName.substringBeforeLast('.')
                        target = File(downloadsDir, "${base}_${System.currentTimeMillis()}.epub")
                    }
                    epub.file.copyTo(target, overwrite = true)
                    target.name
                }
            }
        }

    suspend fun overwriteUri(
        context: Context,
        targetUri: android.net.Uri,
        epub: GeneratedEpub,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val outStream = context.contentResolver.openOutputStream(targetUri, "wt")
                ?: throw IOException("This file location is read-only. Try saving a copy to Downloads instead.")
            outStream.use { out ->
                epub.file.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            Unit
        }
    }

    suspend fun copyFileToUri(
        context: Context,
        sourceFile: File,
        targetUri: android.net.Uri,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val outStream = context.contentResolver.openOutputStream(targetUri, "wt")
                ?: throw IOException("Unable to write to the chosen destination.")
            outStream.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            Unit
        }
    }

    fun buildFileShareIntent(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String,
    ): Intent {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_TITLE, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, chooserTitle)
    }

    fun buildShareIntent(context: Context, epub: GeneratedEpub): Intent =
        buildFileShareIntent(
            context = context,
            file = epub.file,
            mimeType = EpubBuilder.EPUB_MIME_TYPE,
            chooserTitle = "Share or open EPUB",
        )
}
