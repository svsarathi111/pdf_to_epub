package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.epub.EpubBuilder
import com.example.epub.EpubExportHelper
import com.example.epub.EpubMetadata
import com.example.epub.GeneratedEpub
import com.example.ocr.EndpointPreferences
import com.example.ocr.EndpointTestResult
import com.example.ocr.OcrEngineMode
import com.example.ocr.OcrLanguage
import com.example.ocr.PageOcrEngine
import com.example.ocr.PdfMetadata
import com.example.ocr.PdfOcrProcessor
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

        _uiState.update {
            it.copy(
                bannerMessage = null,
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
                    onProgress = { completedCount, total, pageResult ->
                        val nextPage = (completedCount + 1).coerceAtMost(total)
                        _uiState.update { current ->
                            current.copy(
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

                _uiState.update {
                    it.copy(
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

    fun resetForAnotherConversion() {
        conversionJob?.cancel()
        _uiState.update {
            it.copy(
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
