package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.epub.EpubBuilder
import com.example.epub.EpubChapter
import com.example.epub.EpubExportHelper
import com.example.epub.EpubMetadata
import com.example.epub.EpubReader
import com.example.epub.GeneratedEpub
import com.example.epub.LoadedEpubBook
import com.example.export.EpubToDocxExporter
import com.example.export.EpubToPdfExporter
import com.example.export.ExportedDocument
import com.example.ocr.DetectedHeading
import com.example.ocr.EndpointPreferences
import com.example.ocr.EndpointTestResult
import com.example.ocr.OcrEngineMode
import com.example.ocr.OcrLanguage
import com.example.ocr.PageOcrEngine
import com.example.ocr.PageOcrResult
import com.example.ocr.PdfMetadata
import com.example.ocr.PdfOcrProcessor
import com.example.ocr.ReaderFontStyle
import com.example.ocr.RemoteAiOcrEngine
import com.example.ocr.TessdataManager
import com.example.ocr.TessdataStatus
import com.example.ocr.TesseractOcrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

sealed interface ConversionState {
    data object Idle : ConversionState

    data class Converting(
        val currentPage: Int,
        val totalPages: Int,
        val completedPages: Int,
        val activePageNumber: Int,
        val livePreviewText: String,
    ) : ConversionState

    data class Completed(
        val epub: GeneratedEpub,
        val title: String,
        val language: OcrLanguage,
        val previewSnippet: String,
        val savedDownloadName: String? = null,
    ) : ConversionState

    data class Error(val message: String) : ConversionState
}

data class ExtractedPage(
    val pageNumber: Int,
    val text: String,
    val chapterTitle: String = "Page $pageNumber",
    val structuredHtml: String? = null,
    val headings: List<DetectedHeading> = emptyList(),
)

data class ExternalEpubSession(
    val sourceUri: Uri,
    val title: String,
    val author: String,
    val language: OcrLanguage,
    val fileName: String,
    val pages: List<ExtractedPage>,
    val hasUnsavedEdits: Boolean = false,
    val rebuiltEpub: GeneratedEpub? = null,
)

data class ConverterUiState(
    val engineMode: OcrEngineMode = OcrEngineMode.OFFLINE_TESSERACT,
    val selectedLanguage: OcrLanguage = OcrLanguage.TAMIL,
    val endpointUrl: String = "",
    val apiKey: String = "",
    val isOnlineSettingsExpanded: Boolean = true,
    val isTestingConnection: Boolean = false,
    val connectionTestResult: EndpointTestResult? = null,
    val tessdataStatus: TessdataStatus = TessdataStatus(),
    val isImportingModel: Boolean = false,
    val selectedPdf: PdfMetadata? = null,
    val bookTitle: String = "",
    val bookAuthor: String = "Unknown Author",
    val startPageInput: String = "",
    val endPageInput: String = "",
    val detectStructure: Boolean = true,
    val extractedPages: List<ExtractedPage> = emptyList(),
    val externalEpubSession: ExternalEpubSession? = null,
    val isLoadingExternalEpub: Boolean = false,
    val selectedExportEpub: LoadedEpubBook? = null,
    val isLoadingExportEpub: Boolean = false,
    val isExportingDocument: Boolean = false,
    val exportingFormatLabel: String? = null,
    val exportedDocument: ExportedDocument? = null,
    val showPreviewSheet: Boolean = false,
    val isRebuildingEpub: Boolean = false,
    val lastEditSavedToken: Long = 0L,
    val readerTheme: ReaderTheme = ReaderTheme.LIGHT,
    val readerFontSizePx: Int = 17,
    val readerFontStyle: ReaderFontStyle = ReaderFontStyle.TAMIL_SANS,
    val conversionState: ConversionState = ConversionState.Idle,
    val bannerMessage: String? = null,
    val bannerIsError: Boolean = false,
) {
    val isBusy: Boolean
        get() = conversionState is ConversionState.Converting
}

class ConverterViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = EndpointPreferences(appContext)
    private val tessdataManager = TessdataManager(appContext)
    private val pdfProcessor = PdfOcrProcessor(appContext)
    private val epubBuilder = EpubBuilder()
    private val epubReader = EpubReader(appContext)
    private val epubToPdfExporter = EpubToPdfExporter(appContext)
    private val epubToDocxExporter = EpubToDocxExporter(appContext)

    private val tesseractEngine: PageOcrEngine = TesseractOcrEngine(tessdataManager)
    private val remoteAiEngine = RemoteAiOcrEngine(
        endpointUrlProvider = { _uiState.value.endpointUrl },
        apiKeyProvider = { _uiState.value.apiKey },
    )

    private val _uiState = MutableStateFlow(ConverterUiState())
    val uiState: StateFlow<ConverterUiState> = _uiState.asStateFlow()

    private var conversionJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = preferences.settingsFlow.first()
            _uiState.update { state ->
                state.copy(
                    engineMode = saved.engineMode,
                    selectedLanguage = saved.language,
                    endpointUrl = saved.endpointUrl,
                    apiKey = saved.apiKey,
                    readerTheme = ReaderTheme.fromId(saved.readerThemeId),
                    readerFontSizePx = saved.readerFontSizePx,
                    readerFontStyle = saved.readerFontStyle,
                )
            }
        }
        viewModelScope.launch {
            val status = tessdataManager.ensureBundledTessdataCopied()
            _uiState.update { it.copy(tessdataStatus = status) }
        }
    }

    fun selectEngineMode(mode: OcrEngineMode) {
        if (_uiState.value.isBusy) return
        _uiState.update {
            it.copy(
                engineMode = mode,
                isOnlineSettingsExpanded = if (mode == OcrEngineMode.ONLINE_AI) true else it.isOnlineSettingsExpanded,
                bannerMessage = null,
            )
        }
        viewModelScope.launch {
            preferences.saveEngineMode(mode)
        }
    }

    fun toggleOnlineSettingsExpanded() {
        _uiState.update { it.copy(isOnlineSettingsExpanded = !it.isOnlineSettingsExpanded) }
    }

    fun selectLanguage(language: OcrLanguage) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(selectedLanguage = language, bannerMessage = null) }
        viewModelScope.launch {
            preferences.saveLanguage(language)
        }
    }

    fun updateEndpointUrl(url: String) {
        _uiState.update {
            it.copy(
                endpointUrl = url,
                connectionTestResult = null,
            )
        }
        viewModelScope.launch {
            preferences.saveEndpointUrl(url)
        }
    }

    fun updateApiKey(apiKey: String) {
        _uiState.update {
            it.copy(
                apiKey = apiKey,
                connectionTestResult = null,
            )
        }
        viewModelScope.launch {
            preferences.saveApiKey(apiKey)
        }
    }

    fun testRemoteConnection() {
        val state = _uiState.value
        if (state.isTestingConnection) return

        _uiState.update {
            it.copy(
                isTestingConnection = true,
                connectionTestResult = null,
                bannerMessage = null,
            )
        }
        viewModelScope.launch {
            val result = remoteAiEngine.testConnection(
                rawUrl = state.endpointUrl,
                rawApiKey = state.apiKey,
                language = state.selectedLanguage,
            )
            _uiState.update {
                it.copy(
                    isTestingConnection = false,
                    connectionTestResult = result,
                )
            }
        }
    }

    fun importTrainedData(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingModel = true, bannerMessage = null) }
            val result = tessdataManager.importTrainedData(uri)
            val updatedStatus = tessdataManager.getStatus()
            result.fold(
                onSuccess = { fileName ->
                    _uiState.update {
                        it.copy(
                            isImportingModel = false,
                            tessdataStatus = updatedStatus,
                            bannerMessage = "Imported $fileName into offline OCR storage.",
                            bannerIsError = false,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isImportingModel = false,
                            tessdataStatus = updatedStatus,
                            bannerMessage = error.message ?: "Failed to import .traineddata file.",
                            bannerIsError = true,
                        )
                    }
                },
            )
        }
    }

    fun onPdfSelected(uri: Uri) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            try {
                val metadata = pdfProcessor.inspectPdf(uri)
                _uiState.update { state ->
                    state.copy(
                        selectedPdf = metadata,
                        bookTitle = metadata.suggestedTitle,
                        startPageInput = "1",
                        endPageInput = metadata.pageCount.toString(),
                        extractedPages = emptyList(),
                        showPreviewSheet = false,
                        conversionState = ConversionState.Idle,
                        bannerMessage = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        bannerMessage = e.message ?: "Could not read the selected PDF.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun updateBookTitle(title: String) {
        _uiState.update { it.copy(bookTitle = title) }
    }

    fun updateBookAuthor(author: String) {
        _uiState.update { it.copy(bookAuthor = author) }
    }

    fun updateStartPage(input: String) {
        if (input.all { it.isDigit() }) {
            _uiState.update { it.copy(startPageInput = input) }
        }
    }

    fun updateEndPage(input: String) {
        if (input.all { it.isDigit() }) {
            _uiState.update { it.copy(endPageInput = input) }
        }
    }

    fun toggleDetectStructure(enabled: Boolean) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(detectStructure = enabled) }
    }

    fun startConversion() {
        val state = _uiState.value
        val pdf = state.selectedPdf ?: run {
            showErrorBanner("Select a PDF document first.")
            return
        }

        val startPage = state.startPageInput.toIntOrNull() ?: 1
        val endPage = state.endPageInput.toIntOrNull() ?: pdf.pageCount
        if (startPage < 1 || endPage < startPage || endPage > pdf.pageCount) {
            showErrorBanner("Enter a valid page range between 1 and ${pdf.pageCount}.")
            return
        }

        when (state.engineMode) {
            OcrEngineMode.OFFLINE_TESSERACT -> {
                val missing = tessdataManager.missingFilesFor(state.selectedLanguage)
                if (missing.isNotEmpty()) {
                    showErrorBanner(
                        "Missing offline model(s): ${missing.joinToString(", ")}. " +
                            "Import them or switch to Online AI mode."
                    )
                    return
                }
            }
            OcrEngineMode.ONLINE_AI -> {
                try {
                    RemoteAiOcrEngine.validateAndNormalizeUrl(state.endpointUrl)
                } catch (e: IllegalArgumentException) {
                    showErrorBanner(e.message ?: "Enter a valid Online AI Endpoint URL.")
                    return
                }
            }
        }

        val activeEngine: PageOcrEngine = when (state.engineMode) {
            OcrEngineMode.OFFLINE_TESSERACT -> tesseractEngine
            OcrEngineMode.ONLINE_AI -> remoteAiEngine
        }

        val totalPages = (endPage - startPage) + 1
        val title = state.bookTitle.trim().ifEmpty { pdf.suggestedTitle }
        val author = state.bookAuthor.trim().ifEmpty { "Unknown Author" }
        val language = state.selectedLanguage
        val detectStructure = state.detectStructure

        _uiState.update {
            it.copy(
                bannerMessage = null,
                extractedPages = emptyList(),
                showPreviewSheet = false,
                lastEditSavedToken = 0L,
                conversionState = ConversionState.Converting(
                    currentPage = 1,
                    totalPages = totalPages,
                    completedPages = 0,
                    activePageNumber = startPage,
                    livePreviewText = "",
                ),
            )
        }

        conversionJob?.cancel()
        conversionJob = viewModelScope.launch {
            try {
                val results = pdfProcessor.processPages(
                    pdfUri = pdf.uri,
                    startPageInclusive = startPage,
                    endPageInclusive = endPage,
                    language = language,
                    engine = activeEngine,
                    detectStructure = detectStructure,
                    onProgress = { completedCount, total, pageResult ->
                        val nextPage = (completedCount + 1).coerceAtMost(total)
                        _uiState.update { current ->
                            current.copy(
                                extractedPages = current.extractedPages + ExtractedPage(
                                    pageNumber = pageResult.pageNumber,
                                    text = pageResult.text,
                                    structuredHtml = pageResult.structuredHtml,
                                    headings = pageResult.headings,
                                ),
                                conversionState = ConversionState.Converting(
                                    currentPage = nextPage,
                                    totalPages = total,
                                    completedPages = completedCount,
                                    activePageNumber = pageResult.pageNumber,
                                    livePreviewText = pageResult.text.take(650),
                                ),
                            )
                        }
                    },
                )

                val epubOutputDir = File(appContext.cacheDir, "epubs")
                val generatedEpub = epubBuilder.build(
                    outputDir = epubOutputDir,
                    metadata = EpubMetadata(
                        title = title,
                        author = author,
                        language = language,
                    ),
                    pages = results,
                )

                val snippet = results
                    .firstOrNull { it.text.isNotBlank() }
                    ?.text
                    ?.take(420)
                    .orEmpty()

                val finalPages = results.map {
                    ExtractedPage(
                        pageNumber = it.pageNumber,
                        text = it.text,
                        structuredHtml = it.structuredHtml,
                        headings = it.headings,
                    )
                }

                _uiState.update {
                    it.copy(
                        extractedPages = finalPages,
                        conversionState = ConversionState.Completed(
                            epub = generatedEpub,
                            title = title,
                            language = language,
                            previewSnippet = snippet,
                        ),
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        conversionState = ConversionState.Idle,
                        bannerMessage = "Conversion canceled.",
                        bannerIsError = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        conversionState = ConversionState.Error(
                            e.message ?: "An unexpected error occurred during conversion."
                        ),
                        bannerMessage = e.message ?: "Conversion failed.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun cancelConversion() {
        conversionJob?.cancel()
        conversionJob = null
    }

    fun saveEpubToDownloads() {
        val completed = _uiState.value.conversionState as? ConversionState.Completed ?: return
        viewModelScope.launch {
            EpubExportHelper.saveToDownloads(appContext, completed.epub).fold(
                onSuccess = { savedName ->
                    _uiState.update { current ->
                        val updatedState = (current.conversionState as? ConversionState.Completed)
                            ?.copy(savedDownloadName = savedName)
                            ?: current.conversionState
                        current.copy(
                            conversionState = updatedState,
                            bannerMessage = "Saved to Downloads/$savedName",
                            bannerIsError = false,
                        )
                    }
                },
                onFailure = { error ->
                    showErrorBanner(error.message ?: "Failed to save EPUB to Downloads.")
                },
            )
        }
    }

    fun openPreview() {
        val state = _uiState.value
        if (state.conversionState is ConversionState.Completed && state.extractedPages.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    externalEpubSession = null,
                    showPreviewSheet = true,
                )
            }
        }
    }

    fun openExternalEpub(uri: Uri) {
        if (_uiState.value.isLoadingExternalEpub) return
        _uiState.update {
            it.copy(
                isLoadingExternalEpub = true,
                bannerMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                val loaded = epubReader.readFromUri(uri)
                val pages = loaded.chapters.map { chapter ->
                    ExtractedPage(
                        pageNumber = chapter.pageNumber,
                        text = chapter.text,
                        chapterTitle = chapter.title,
                        structuredHtml = chapter.bodyHtml,
                    )
                }
                _uiState.update {
                    it.copy(
                        isLoadingExternalEpub = false,
                        externalEpubSession = ExternalEpubSession(
                            sourceUri = uri,
                            title = loaded.title,
                            author = loaded.author,
                            language = loaded.language,
                            fileName = loaded.fileName,
                            pages = pages,
                            hasUnsavedEdits = false,
                            rebuiltEpub = null,
                        ),
                        showPreviewSheet = true,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingExternalEpub = false,
                        bannerMessage = e.message ?: "Unable to open the selected EPUB file.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun closePreview() {
        _uiState.update {
            it.copy(
                showPreviewSheet = false,
                externalEpubSession = null,
            )
        }
    }

    fun updateReaderTheme(theme: ReaderTheme) {
        _uiState.update { it.copy(readerTheme = theme) }
        viewModelScope.launch {
            preferences.saveReaderTheme(theme.name)
        }
    }

    fun updateReaderFontSize(sizePx: Int) {
        val clamped = sizePx.coerceIn(13, 28)
        _uiState.update { it.copy(readerFontSizePx = clamped) }
        viewModelScope.launch {
            preferences.saveReaderFontSize(clamped)
        }
    }

    fun updateReaderFontStyle(style: ReaderFontStyle) {
        _uiState.update { it.copy(readerFontStyle = style) }
        viewModelScope.launch {
            preferences.saveReaderFontStyle(style)
        }
    }

    /**
     * Updates the extracted Unicode text for a specific page (either in a freshly converted
     * book or an external EPUB opened in Reader mode) and immediately rebuilds the temporary
     * EPUB 3.0 file so saving/sharing always reflects the latest edits.
     */
    fun updatePageText(pageNumber: Int, newText: String) {
        val currentState = _uiState.value
        val external = currentState.externalEpubSession

        if (external != null) {
            val updatedPages = external.pages.map { page ->
                if (page.pageNumber == pageNumber) {
                    page.copy(text = newText, structuredHtml = null, headings = emptyList())
                } else {
                    page
                }
            }
            if (updatedPages == external.pages) return

            _uiState.update {
                it.copy(
                    externalEpubSession = external.copy(
                        pages = updatedPages,
                        hasUnsavedEdits = true,
                    ),
                    isRebuildingEpub = true,
                )
            }

            viewModelScope.launch {
                try {
                    val rebuilt = epubBuilder.build(
                        outputDir = File(appContext.cacheDir, "epubs"),
                        metadata = EpubMetadata(
                            title = external.title,
                            author = external.author,
                            language = external.language,
                        ),
                        pages = updatedPages.map {
                            PageOcrResult(
                                pageNumber = it.pageNumber,
                                text = it.text,
                                structuredHtml = it.structuredHtml,
                                headings = it.headings,
                            )
                        },
                    )

                    _uiState.update { state ->
                        val activeExternal = state.externalEpubSession
                        state.copy(
                            externalEpubSession = activeExternal?.copy(
                                rebuiltEpub = rebuilt,
                                hasUnsavedEdits = true,
                            ),
                            isRebuildingEpub = false,
                            lastEditSavedToken = System.currentTimeMillis(),
                        )
                    }
                } catch (e: Exception) {
                    _uiState.update { state ->
                        state.copy(
                            isRebuildingEpub = false,
                            bannerMessage = e.message ?: "Failed to rebuild EPUB after edit.",
                            bannerIsError = true,
                        )
                    }
                }
            }
            return
        }

        val completed = currentState.conversionState as? ConversionState.Completed ?: return
        val updatedPages = currentState.extractedPages.map { page ->
            if (page.pageNumber == pageNumber) {
                page.copy(text = newText, structuredHtml = null, headings = emptyList())
            } else {
                page
            }
        }
        if (updatedPages == currentState.extractedPages) return

        val title = completed.title
        val author = currentState.bookAuthor.trim().ifEmpty { "Unknown Author" }
        val language = completed.language

        _uiState.update {
            it.copy(
                extractedPages = updatedPages,
                isRebuildingEpub = true,
            )
        }

        viewModelScope.launch {
            try {
                val rebuilt = epubBuilder.build(
                    outputDir = File(appContext.cacheDir, "epubs"),
                    metadata = EpubMetadata(
                        title = title,
                        author = author,
                        language = language,
                    ),
                    pages = updatedPages.map {
                        PageOcrResult(
                            pageNumber = it.pageNumber,
                            text = it.text,
                            structuredHtml = it.structuredHtml,
                            headings = it.headings,
                        )
                    },
                )

                val refreshedSnippet = updatedPages
                    .firstOrNull { it.text.isNotBlank() }
                    ?.text
                    ?.take(420)
                    .orEmpty()

                _uiState.update { state ->
                    val updatedCompleted = (state.conversionState as? ConversionState.Completed)?.copy(
                        epub = rebuilt,
                        previewSnippet = refreshedSnippet,
                        savedDownloadName = null,
                    ) ?: state.conversionState

                    state.copy(
                        conversionState = updatedCompleted,
                        isRebuildingEpub = false,
                        lastEditSavedToken = System.currentTimeMillis(),
                    )
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        isRebuildingEpub = false,
                        bannerMessage = e.message ?: "Failed to rebuild EPUB after edit.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    /**
     * Overwrites the originally opened external EPUB file using SAF write access.
     * Falls back with a clear message if the document provider is read-only.
     */
    fun saveExternalEditsToOriginal() {
        val external = _uiState.value.externalEpubSession ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isRebuildingEpub = true) }
            try {
                val epub = external.rebuiltEpub ?: epubBuilder.build(
                    outputDir = File(appContext.cacheDir, "epubs"),
                    metadata = EpubMetadata(
                        title = external.title,
                        author = external.author,
                        language = external.language,
                    ),
                    pages = external.pages.map {
                        PageOcrResult(
                            pageNumber = it.pageNumber,
                            text = it.text,
                            structuredHtml = it.structuredHtml,
                            headings = it.headings,
                        )
                    },
                )

                EpubExportHelper.overwriteUri(appContext, external.sourceUri, epub).fold(
                    onSuccess = {
                        _uiState.update { state ->
                            state.copy(
                                externalEpubSession = state.externalEpubSession?.copy(
                                    rebuiltEpub = epub,
                                    hasUnsavedEdits = false,
                                ),
                                isRebuildingEpub = false,
                                lastEditSavedToken = System.currentTimeMillis(),
                                bannerMessage = "Saved changes to ${external.fileName}.",
                                bannerIsError = false,
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update { state ->
                            state.copy(
                                externalEpubSession = state.externalEpubSession?.copy(rebuiltEpub = epub),
                                isRebuildingEpub = false,
                                bannerMessage = error.message
                                    ?: "Could not overwrite original file. Try Save Copy to Downloads.",
                                bannerIsError = true,
                            )
                        }
                    },
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRebuildingEpub = false,
                        bannerMessage = e.message ?: "Failed to save EPUB.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    /**
     * Saves the active reader book (edited external EPUB or converted EPUB) to Downloads.
     */
    fun saveActiveReaderBookToDownloads() {
        val state = _uiState.value
        val external = state.externalEpubSession
        if (external == null) {
            saveEpubToDownloads()
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRebuildingEpub = true) }
            try {
                val epub = external.rebuiltEpub ?: epubBuilder.build(
                    outputDir = File(appContext.cacheDir, "epubs"),
                    metadata = EpubMetadata(
                        title = external.title,
                        author = external.author,
                        language = external.language,
                    ),
                    pages = external.pages.map {
                        PageOcrResult(
                            pageNumber = it.pageNumber,
                            text = it.text,
                            structuredHtml = it.structuredHtml,
                            headings = it.headings,
                        )
                    },
                )
                EpubExportHelper.saveToDownloads(appContext, epub).fold(
                    onSuccess = { savedName ->
                        _uiState.update { current ->
                            current.copy(
                                externalEpubSession = current.externalEpubSession?.copy(
                                    rebuiltEpub = epub,
                                    hasUnsavedEdits = false,
                                ),
                                isRebuildingEpub = false,
                                lastEditSavedToken = System.currentTimeMillis(),
                                bannerMessage = "Saved to Downloads/$savedName",
                                bannerIsError = false,
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isRebuildingEpub = false,
                                bannerMessage = error.message ?: "Failed to save EPUB copy.",
                                bannerIsError = true,
                            )
                        }
                    },
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRebuildingEpub = false,
                        bannerMessage = e.message ?: "Failed to build EPUB copy.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun selectEpubForExport(uri: Uri) {
        if (_uiState.value.isLoadingExportEpub || _uiState.value.isExportingDocument) return
        _uiState.update {
            it.copy(
                isLoadingExportEpub = true,
                exportedDocument = null,
                bannerMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                val loaded = epubReader.readFromUri(uri)
                _uiState.update {
                    it.copy(
                        isLoadingExportEpub = false,
                        selectedExportEpub = loaded,
                        bannerMessage = "Loaded ${loaded.fileName} (${loaded.chapters.size} pages) for export.",
                        bannerIsError = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingExportEpub = false,
                        bannerMessage = e.message ?: "Unable to read the selected EPUB file.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun convertEpubToPdf(book: LoadedEpubBook? = _uiState.value.selectedExportEpub) {
        val target = book ?: run {
            showErrorBanner("Select an EPUB file first.")
            return
        }
        if (_uiState.value.isExportingDocument) return
        _uiState.update {
            it.copy(
                isExportingDocument = true,
                exportingFormatLabel = "PDF",
                exportedDocument = null,
                bannerMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                val exported = epubToPdfExporter.export(target)
                _uiState.update {
                    it.copy(
                        isExportingDocument = false,
                        exportingFormatLabel = null,
                        exportedDocument = exported,
                        bannerMessage = "PDF ready: ${exported.fileName}",
                        bannerIsError = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isExportingDocument = false,
                        exportingFormatLabel = null,
                        bannerMessage = e.message ?: "Failed to export EPUB to PDF.",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun convertEpubToDocx(book: LoadedEpubBook? = _uiState.value.selectedExportEpub) {
        val target = book ?: run {
            showErrorBanner("Select an EPUB file first.")
            return
        }
        if (_uiState.value.isExportingDocument) return
        _uiState.update {
            it.copy(
                isExportingDocument = true,
                exportingFormatLabel = "DOCX",
                exportedDocument = null,
                bannerMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                val exported = epubToDocxExporter.export(target)
                _uiState.update {
                    it.copy(
                        isExportingDocument = false,
                        exportingFormatLabel = null,
                        exportedDocument = exported,
                        bannerMessage = "Word document ready: ${exported.fileName}",
                        bannerIsError = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isExportingDocument = false,
                        exportingFormatLabel = null,
                        bannerMessage = e.message ?: "Failed to export EPUB to Word (.docx).",
                        bannerIsError = true,
                    )
                }
            }
        }
    }

    fun convertActiveReaderBookToPdf() {
        val book = buildActiveReaderBook() ?: run {
            showErrorBanner("No active EPUB book to export.")
            return
        }
        convertEpubToPdf(book)
    }

    fun convertActiveReaderBookToDocx() {
        val book = buildActiveReaderBook() ?: run {
            showErrorBanner("No active EPUB book to export.")
            return
        }
        convertEpubToDocx(book)
    }

    fun saveExportedDocumentToUri(targetUri: Uri) {
        val doc = _uiState.value.exportedDocument ?: return
        viewModelScope.launch {
            EpubExportHelper.copyFileToUri(appContext, doc.file, targetUri).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            bannerMessage = "Saved ${doc.fileName}",
                            bannerIsError = false,
                        )
                    }
                },
                onFailure = { error ->
                    showErrorBanner(error.message ?: "Failed to save exported file.")
                },
            )
        }
    }

    fun clearExportedDocument() {
        _uiState.update { it.copy(exportedDocument = null) }
    }

    private fun buildActiveReaderBook(): LoadedEpubBook? {
        val state = _uiState.value
        val external = state.externalEpubSession
        if (external != null && external.pages.isNotEmpty()) {
            return LoadedEpubBook(
                title = external.title,
                author = external.author,
                language = external.language,
                fileName = external.fileName,
                chapters = external.pages.sortedBy { it.pageNumber }.map { page ->
                    EpubChapter(
                        pageNumber = page.pageNumber,
                        title = page.chapterTitle,
                        text = page.text,
                        bodyHtml = page.structuredHtml,
                    )
                },
            )
        }
        val completed = state.conversionState as? ConversionState.Completed ?: return null
        if (state.extractedPages.isEmpty()) return null
        return LoadedEpubBook(
            title = completed.title,
            author = state.bookAuthor.trim().ifEmpty { "Unknown Author" },
            language = completed.language,
            fileName = completed.epub.fileName,
            chapters = state.extractedPages.sortedBy { it.pageNumber }.map { page ->
                EpubChapter(
                    pageNumber = page.pageNumber,
                    title = page.chapterTitle,
                    text = page.text,
                    bodyHtml = page.structuredHtml,
                )
            },
        )
    }

    fun resetForAnotherConversion() {
        conversionJob?.cancel()
        _uiState.update {
            it.copy(
                extractedPages = emptyList(),
                showPreviewSheet = false,
                isRebuildingEpub = false,
                lastEditSavedToken = 0L,
                conversionState = ConversionState.Idle,
                bannerMessage = null,
            )
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    private fun showErrorBanner(message: String) {
        _uiState.update {
            it.copy(
                bannerMessage = message,
                bannerIsError = true,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        conversionJob?.cancel()
        viewModelScope.launch {
            tesseractEngine.release()
        }
    }
}
