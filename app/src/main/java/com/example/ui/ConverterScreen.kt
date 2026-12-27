package com.example.ui

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.epub.EpubExportHelper
import com.example.export.EpubToDocxExporter
import com.example.export.EpubToPdfExporter
import com.example.export.ExportedDocument
import com.example.ocr.OcrEngineMode
import com.example.ocr.OcrLanguage
import com.example.ui.theme.NotoSansTamilFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConverterScreen(
    viewModel: ConverterViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onPdfSelected(uri)
        }
    }

    val trainedDataPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importTrainedData(uri)
        }
    }

    val epubPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.openExternalEpub(uri)
        }
    }

    val epubExportPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.selectEpubForExport(uri)
        }
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(EpubToPdfExporter.MIME_PDF),
    ) { uri ->
        if (uri != null) {
            viewModel.saveExportedDocumentToUri(uri)
        }
    }

    val createDocxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(EpubToDocxExporter.MIME_DOCX),
    ) { uri ->
        if (uri != null) {
            viewModel.saveExportedDocumentToUri(uri)
        }
    }

    val saveExportedDocument: (ExportedDocument) -> Unit = { doc ->
        if (doc.mimeType == EpubToDocxExporter.MIME_DOCX) {
            createDocxLauncher.launch(doc.fileName)
        } else {
            createPdfLauncher.launch(doc.fileName)
        }
    }

    val shareExportedDocument: (ExportedDocument) -> Unit = { doc ->
        try {
            val intent = EpubExportHelper.buildFileShareIntent(
                context = context,
                file = doc.file,
                mimeType = doc.mimeType,
                chooserTitle = "Share or open ${doc.fileName}",
            )
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                context,
                "No app found to open or share this file.",
                Toast.LENGTH_SHORT,
            ).show()
        } catch (e: Exception) {
            Toast.makeText(
                context,
                e.message ?: "Unable to share exported file.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val scrollState = rememberScrollState()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Editorial Hero Banner
                EditorialHeroBanner(engineMode = state.engineMode)

                // Quick action: Open any .epub file from device directly in the built-in Reader
                Surface(
                    onClick = {
                        epubPickerLauncher.launch(
                            arrayOf("application/epub+zip", "application/octet-stream")
                        )
                    },
                    enabled = !state.isLoadingExternalEpub,
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_system_epub_button"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.secondary),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state.isLoadingExternalEpub) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = stringResource(R.string.cd_open_epub),
                                    tint = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.action_open_epub_file),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = stringResource(R.string.open_epub_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Status / error notification banner
                AnimatedVisibility(
                    visible = state.bannerMessage != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    state.bannerMessage?.let { message ->
                        StatusBanner(
                            message = message,
                            isError = state.bannerIsError,
                            onDismiss = viewModel::dismissBanner,
                        )
                    }
                }

                // 2. OCR Engine Toggle & Conditional Configuration Card
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.section_engine),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val engineOptions = listOf(
                                Triple(
                                    OcrEngineMode.OFFLINE_TESSERACT,
                                    stringResource(R.string.engine_offline),
                                    Icons.Rounded.Memory,
                                ),
                                Triple(
                                    OcrEngineMode.ONLINE_AI,
                                    stringResource(R.string.engine_online),
                                    Icons.Rounded.AutoAwesome,
                                ),
                            )
                            engineOptions.forEachIndexed { index, (mode, label, icon) ->
                                val selected = state.engineMode == mode
                                SegmentedButton(
                                    selected = selected,
                                    enabled = !state.isBusy,
                                    onClick = { viewModel.selectEngineMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = engineOptions.size,
                                    ),
                                    icon = {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    modifier = Modifier.testTag(
                                        if (mode == OcrEngineMode.OFFLINE_TESSERACT) {
                                            "engine_offline_button"
                                        } else {
                                            "engine_online_button"
                                        }
                                    ),
                                ) {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = state.engineMode == OcrEngineMode.OFFLINE_TESSERACT,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            OfflineModelsStrip(
                                status = state.tessdataStatus,
                                isImporting = state.isImportingModel,
                                onImportClick = {
                                    trainedDataPickerLauncher.launch(arrayOf("*/*"))
                                },
                            )
                        }

                        AnimatedVisibility(
                            visible = state.engineMode == OcrEngineMode.ONLINE_AI,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            OnlineEndpointCard(
                                expanded = state.isOnlineSettingsExpanded,
                                onToggleExpanded = viewModel::toggleOnlineSettingsExpanded,
                                endpointUrl = state.endpointUrl,
                                onEndpointUrlChange = viewModel::updateEndpointUrl,
                                apiKey = state.apiKey,
                                onApiKeyChange = viewModel::updateApiKey,
                                isTesting = state.isTestingConnection,
                                testResult = state.connectionTestResult,
                                onTestConnection = viewModel::testRemoteConnection,
                            )
                        }
                    }
                }

                // 3. Language Mode Selector
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.section_language),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val languageOptions = listOf(
                                OcrLanguage.TAMIL to stringResource(R.string.lang_tamil),
                                OcrLanguage.ENGLISH to stringResource(R.string.lang_english),
                                OcrLanguage.BILINGUAL to stringResource(R.string.lang_bilingual),
                            )
                            languageOptions.forEachIndexed { index, (language, label) ->
                                SegmentedButton(
                                    selected = state.selectedLanguage == language,
                                    enabled = !state.isBusy,
                                    onClick = { viewModel.selectLanguage(language) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = languageOptions.size,
                                    ),
                                    modifier = Modifier.testTag("lang_${language.code}_button"),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = NotoSansTamilFontFamily,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        val languageHint = when (state.selectedLanguage) {
                            OcrLanguage.TAMIL -> stringResource(R.string.lang_tamil_hint)
                            OcrLanguage.ENGLISH -> stringResource(R.string.lang_english_hint)
                            OcrLanguage.BILINGUAL -> stringResource(R.string.lang_bilingual_hint)
                        }
                        Text(
                            text = languageHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 4. Source PDF & Book Metadata Card
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.section_document),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        val pdf = state.selectedPdf
                        if (pdf == null) {
                            PdfDocumentPlaceholder(
                                onSelectPdf = {
                                    pdfPickerLauncher.launch(arrayOf("application/pdf"))
                                },
                            )
                        } else {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Description,
                                            contentDescription = stringResource(R.string.cd_pdf_icon),
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pdf.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${stringResource(R.string.page_count_format, pdf.pageCount)} · ${formatFileSize(pdf.fileSizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    TextButton(
                                        onClick = {
                                            pdfPickerLauncher.launch(arrayOf("application/pdf"))
                                        },
                                        enabled = !state.isBusy,
                                        modifier = Modifier.testTag("change_pdf_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.change_pdf))
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = state.bookTitle,
                            onValueChange = viewModel::updateBookTitle,
                            enabled = !state.isBusy,
                            label = { Text(stringResource(R.string.book_title_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("book_title_input"),
                        )

                        OutlinedTextField(
                            value = state.bookAuthor,
                            onValueChange = viewModel::updateBookAuthor,
                            enabled = !state.isBusy,
                            label = { Text(stringResource(R.string.book_author_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("book_author_input"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedTextField(
                                value = state.startPageInput,
                                onValueChange = viewModel::updateStartPage,
                                enabled = !state.isBusy && pdf != null,
                                label = { Text(stringResource(R.string.start_page_label)) },
                                placeholder = { Text("1") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("start_page_input"),
                            )
                            OutlinedTextField(
                                value = state.endPageInput,
                                onValueChange = viewModel::updateEndPage,
                                enabled = !state.isBusy && pdf != null,
                                label = { Text(stringResource(R.string.end_page_label)) },
                                placeholder = { Text(pdf?.pageCount?.toString() ?: "All") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("end_page_input"),
                            )
                        }

                        // Structure detection toggle (enabled by default)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !state.isBusy) {
                                    viewModel.toggleDetectStructure(!state.detectStructure)
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.structure_detect_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.structure_detect_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.detectStructure,
                                    onCheckedChange = viewModel::toggleDetectStructure,
                                    enabled = !state.isBusy,
                                    modifier = Modifier.testTag("detect_structure_switch"),
                                )
                            }
                        }
                    }
                }

                // 5. Action / Progress / Completion Section
                when (val convState = state.conversionState) {
                    is ConversionState.Converting -> {
                        ConversionProgressCard(
                            state = convState,
                            onCancel = viewModel::cancelConversion,
                        )
                    }

                    is ConversionState.Completed -> {
                        CompletedEpubCard(
                            state = convState,
                            onPreviewAndEdit = viewModel::openPreview,
                            onSaveToDownloads = viewModel::saveEpubToDownloads,
                            onShareEpub = {
                                try {
                                    val shareIntent = EpubExportHelper.buildShareIntent(
                                        context = context,
                                        epub = convState.epub,
                                    )
                                    context.startActivity(shareIntent)
                                } catch (e: ActivityNotFoundException) {
                                    Toast.makeText(
                                        context,
                                        "No app found to open or share EPUB files.",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } catch (e: Exception) {
                                    Toast.makeText(
                                        context,
                                        e.message ?: "Unable to share EPUB file.",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onConvertAnother = viewModel::resetForAnotherConversion,
                        )
                    }

                    is ConversionState.Idle, is ConversionState.Error -> {
                        Button(
                            onClick = viewModel::startConversion,
                            enabled = state.selectedPdf != null,
                            contentPadding = PaddingValues(vertical = 16.dp),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("convert_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.action_start_conversion),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }

                // 6. Offline EPUB-to-PDF / Word (.docx) Converter Card
                ExportEpubCard(
                    selectedBook = state.selectedExportEpub,
                    isLoadingBook = state.isLoadingExportEpub,
                    isExporting = state.isExportingDocument,
                    exportingFormatLabel = state.exportingFormatLabel,
                    exportedDocument = state.exportedDocument,
                    onPickEpub = {
                        epubExportPickerLauncher.launch(
                            arrayOf("application/epub+zip", "application/octet-stream")
                        )
                    },
                    onConvertToPdf = { viewModel.convertEpubToPdf() },
                    onConvertToDocx = { viewModel.convertEpubToDocx() },
                    onSaveExportedAs = saveExportedDocument,
                    onShareExported = shareExportedDocument,
                    onDismissExported = viewModel::clearExportedDocument,
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // Full-screen EPUB Reader / Previewer & Quick Text Editor overlay
    val externalSession = state.externalEpubSession
    val completedState = state.conversionState as? ConversionState.Completed
    val hasExternalBook = externalSession != null && externalSession.pages.isNotEmpty()
    val hasConvertedBook = completedState != null && state.extractedPages.isNotEmpty()

    AnimatedVisibility(
        visible = state.showPreviewSheet && (hasExternalBook || hasConvertedBook),
        enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                externalSession != null && externalSession.pages.isNotEmpty() -> {
                    EpubPreviewScreen(
                        bookTitle = externalSession.title,
                        language = externalSession.language,
                        pages = externalSession.pages,
                        isExternalBook = true,
                        hasUnsavedEdits = externalSession.hasUnsavedEdits,
                        readerTheme = state.readerTheme,
                        readerFontSizePx = state.readerFontSizePx,
                        readerFontStyle = state.readerFontStyle,
                        onReaderThemeChange = viewModel::updateReaderTheme,
                        onReaderFontSizeChange = viewModel::updateReaderFontSize,
                        onReaderFontStyleChange = viewModel::updateReaderFontStyle,
                        isRebuildingEpub = state.isRebuildingEpub,
                        lastEditSavedToken = state.lastEditSavedToken,
                        onUpdatePageText = viewModel::updatePageText,
                        onSaveToOriginal = viewModel::saveExternalEditsToOriginal,
                        onSaveCopyToDownloads = viewModel::saveActiveReaderBookToDownloads,
                        onShareEpub = externalSession.rebuiltEpub?.let { epub ->
                            {
                                try {
                                    val shareIntent = EpubExportHelper.buildShareIntent(context, epub)
                                    context.startActivity(shareIntent)
                                } catch (e: Exception) {
                                    Toast.makeText(
                                        context,
                                        e.message ?: "Unable to share EPUB file.",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        },
                        onExportPdf = viewModel::convertActiveReaderBookToPdf,
                        onExportDocx = viewModel::convertActiveReaderBookToDocx,
                        isExportingDocument = state.isExportingDocument,
                        bannerMessage = state.bannerMessage,
                        bannerIsError = state.bannerIsError,
                        onDismissBanner = viewModel::dismissBanner,
                        onClose = viewModel::closePreview,
                    )
                }

                completedState != null && state.extractedPages.isNotEmpty() -> {
                    EpubPreviewScreen(
                        bookTitle = completedState.title,
                        language = completedState.language,
                        pages = state.extractedPages,
                        isExternalBook = false,
                        hasUnsavedEdits = false,
                        readerTheme = state.readerTheme,
                        readerFontSizePx = state.readerFontSizePx,
                        readerFontStyle = state.readerFontStyle,
                        onReaderThemeChange = viewModel::updateReaderTheme,
                        onReaderFontSizeChange = viewModel::updateReaderFontSize,
                        onReaderFontStyleChange = viewModel::updateReaderFontStyle,
                        isRebuildingEpub = state.isRebuildingEpub,
                        lastEditSavedToken = state.lastEditSavedToken,
                        onUpdatePageText = viewModel::updatePageText,
                        onSaveToOriginal = null,
                        onSaveCopyToDownloads = viewModel::saveActiveReaderBookToDownloads,
                        onShareEpub = {
                            try {
                                val shareIntent = EpubExportHelper.buildShareIntent(context, completedState.epub)
                                context.startActivity(shareIntent)
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    e.message ?: "Unable to share EPUB file.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onExportPdf = viewModel::convertActiveReaderBookToPdf,
                        onExportDocx = viewModel::convertActiveReaderBookToDocx,
                        isExportingDocument = state.isExportingDocument,
                        bannerMessage = state.bannerMessage,
                        bannerIsError = state.bannerIsError,
                        onDismissBanner = viewModel::dismissBanner,
                        onClose = viewModel::closePreview,
                    )
                }
            }

            // Show Save As / Share actions right inside Reader if export completes there
            AnimatedVisibility(
                visible = state.exportedDocument != null && !state.isExportingDocument,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 76.dp)
                    .widthIn(max = 520.dp),
            ) {
                state.exportedDocument?.let { doc ->
                    ExportedDocumentReadyBanner(
                        doc = doc,
                        onSaveAs = { saveExportedDocument(doc) },
                        onShare = { shareExportedDocument(doc) },
                        onDismiss = viewModel::clearExportedDocument,
                    )
                }
            }
        }
    }
}
