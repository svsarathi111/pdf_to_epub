package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException

/**
 * Package-private bridge inside `android.print` allowing direct instantiation of
 * `PrintDocumentAdapter.LayoutResultCallback` and `WriteResultCallback` so a WebView
 * can render paginated vector PDFs directly to a local file offline.
 */
class PdfPrintHelper(private val printAttributes: PrintAttributes) {

    fun printToFile(
        printAdapter: PrintDocumentAdapter,
        outputFile: File,
        onSuccess: () -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        val parent = outputFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        if (outputFile.exists()) {
            outputFile.delete()
        }

        val cancellationSignal = CancellationSignal()

        printAdapter.onLayout(
            null,
            printAttributes,
            cancellationSignal,
            object : PrintDocumentAdapter.LayoutResultCallback() {
                override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                    val pfd = try {
                        outputFile.createNewFile()
                        ParcelFileDescriptor.open(
                            outputFile,
                            ParcelFileDescriptor.MODE_CREATE or
                                ParcelFileDescriptor.MODE_TRUNCATE or
                                ParcelFileDescriptor.MODE_READ_WRITE,
                        )
                    } catch (e: Exception) {
                        onError(e)
                        return
                    }

                    printAdapter.onWrite(
                        arrayOf(PageRange.ALL_PAGES),
                        pfd,
                        cancellationSignal,
                        object : PrintDocumentAdapter.WriteResultCallback() {
                            override fun onWriteFinished(pages: Array<out PageRange>?) {
                                try {
                                    pfd.close()
                                } catch (_: IOException) {
                                    // Ignore close errors after successful write
                                }
                                if (outputFile.exists() && outputFile.length() > 0L) {
                                    onSuccess()
                                } else {
                                    onError(IOException("Generated PDF file is empty."))
                                }
                            }

                            override fun onWriteFailed(error: CharSequence?) {
                                try {
                                    pfd.close()
                                } catch (_: IOException) {
                                    // Ignore close error
                                }
                                onError(IOException(error?.toString() ?: "PDF write failed."))
                            }

                            override fun onWriteCancelled() {
                                try {
                                    pfd.close()
                                } catch (_: IOException) {
                                    // Ignore close error
                                }
                                onError(IOException("PDF generation was cancelled."))
                            }
                        },
                    )
                }

                override fun onLayoutFailed(error: CharSequence?) {
                    onError(IOException(error?.toString() ?: "PDF layout failed."))
                }

                override fun onLayoutCancelled() {
                    onError(IOException("PDF layout was cancelled."))
                }
            },
            null,
        )
    }
}
