package com.example.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.epub.EpubBuilder
import com.example.ocr.OcrLanguage
import com.example.ocr.ReaderFontStyle
import com.example.ui.theme.NotoSansTamilFontFamily
import com.example.ui.theme.OnSuccessContainer
import com.example.ui.theme.PlayfairDisplayFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SuccessContainer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class ReaderTheme(
    val backgroundHex: String,
    val textHex: String,
    val mutedHex: String,
    val borderHex: String,
    val androidBgColor: Int,
) {
    LIGHT(
        backgroundHex = "#FAF7F2",
        textHex = "#1C1B19",
        mutedHex = "#6E675D",
        borderHex = "#DDD5C8",
        androidBgColor = AndroidColor.parseColor("#FAF7F2"),
    ),
    SEPIA(
        backgroundHex = "#F3E8D2",
        textHex = "#3B2F23",
        mutedHex = "#7A6751",
        borderHex = "#D6C4A4",
        androidBgColor = AndroidColor.parseColor("#F3E8D2"),
    ),
    DARK(
        backgroundHex = "#17191C",
        textHex = "#E9E4DC",
        mutedHex = "#9E978D",
        borderHex = "#33373E",
        androidBgColor = AndroidColor.parseColor("#17191C"),
    ),
    ;

    companion object {
        fun fromId(id: String?): ReaderTheme =
            entries.firstOrNull { it.name.equals(id, ignoreCase = true) } ?: LIGHT
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubPreviewScreen(
    bookTitle: String,
    language: OcrLanguage,
    pages: List<ExtractedPage>,
    isReadOnlyViewer: Boolean,
    readerTheme: ReaderTheme,
    readerFontSizePx: Int,
    readerFontStyle: ReaderFontStyle,
    onReaderThemeChange: (ReaderTheme) -> Unit,
    onReaderFontSizeChange: (Int) -> Unit,
    onReaderFontStyleChange: (ReaderFontStyle) -> Unit,
    isRebuildingEpub: Boolean,
    lastEditSavedToken: Long,
    onUpdatePageText: (pageNumber: Int, newText: String) -> Unit,
    onClose: () -> Unit,
) {
    if (pages.isEmpty()) {
        onClose()
        return
    }

    val epubBuilder = remember { EpubBuilder() }

    var currentIndex by rememberSaveable(bookTitle, pages.size) { mutableIntStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, pages.lastIndex)
    val activePage = pages[safeIndex]

    var isEditMode by rememberSaveable { mutableStateOf(false) }
    var showDisplaySettings by rememberSaveable { mutableStateOf(false) }
    var chapterMenuExpanded by remember { mutableStateOf(false) }
    var draftText by remember(activePage.pageNumber, activePage.text) {
        mutableStateOf(activePage.text)
    }

    // Ensure edit mode is disabled if viewing an external read-only EPUB file.
    LaunchedEffect(isReadOnlyViewer) {
        if (isReadOnlyViewer && isEditMode) {
            isEditMode = false
        }
    }

    var showSavedBadge by remember { mutableStateOf(false) }
    LaunchedEffect(lastEditSavedToken) {
        if (lastEditSavedToken > 0L) {
            showSavedBadge = true
            delay(2200)
            showSavedBadge = false
        }
    }

    BackHandler {
        when {
            showDisplaySettings -> showDisplaySettings = false
            isEditMode -> {
                draftText = activePage.text
                isEditMode = false
            }
            else -> onClose()
        }
    }

    val renderedHtml = remember(
        bookTitle,
        activePage.pageNumber,
        activePage.chapterTitle,
        activePage.text,
        language,
        readerTheme,
        readerFontSizePx,
        readerFontStyle,
    ) {
        epubBuilder.buildPreviewHtml(
            bookTitle = bookTitle,
            pageNumber = activePage.pageNumber,
            text = activePage.text,
            xmlLang = language.xmlLang,
            backgroundHex = readerTheme.backgroundHex,
            textHex = readerTheme.textHex,
            mutedHex = readerTheme.mutedHex,
            borderHex = readerTheme.borderHex,
            fontSizePx = readerFontSizePx,
            fontFamilyCss = readerFontStyle.cssFontFamily,
            lineHeight = if (readerFontStyle == ReaderFontStyle.EDITORIAL_SERIF) 1.7f else 1.65f,
            chapterHeading = activePage.chapterTitle,
        )
    }

    val switchToIndex: (Int) -> Unit = { targetIndex ->
        if (!isReadOnlyViewer && isEditMode && draftText != activePage.text) {
            onUpdatePageText(activePage.pageNumber, draftText)
        }
        currentIndex = targetIndex.coerceIn(0, pages.lastIndex)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                if (!isReadOnlyViewer && isEditMode && draftText != activePage.text) {
                                    onUpdatePageText(activePage.pageNumber, draftText)
                                }
                                onClose()
                            },
                            modifier = Modifier.testTag("close_preview_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_close_preview),
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = bookTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.preview_chapter_position,
                                        activePage.pageNumber,
                                        safeIndex + 1,
                                        pages.size,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                when {
                                    isReadOnlyViewer -> {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.reader_badge_external),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                            )
                                        }
                                    }

                                    isRebuildingEpub -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(11.dp),
                                            strokeWidth = 1.6.dp,
                                        )
                                        Text(
                                            text = stringResource(R.string.preview_rebuilding),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }

                                    showSavedBadge -> {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = SuccessContainer,
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = OnSuccessContainer,
                                                    modifier = Modifier.size(11.dp),
                                                )
                                                Text(
                                                    text = stringResource(R.string.preview_saved_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = OnSuccessContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!isEditMode) {
                            IconButton(
                                onClick = { showDisplaySettings = !showDisplaySettings },
                                modifier = Modifier.testTag("toggle_reader_settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FormatSize,
                                    contentDescription = stringResource(R.string.cd_reader_settings),
                                    tint = if (showDisplaySettings) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }

                        if (!isReadOnlyViewer) {
                            FilledTonalButton(
                                onClick = {
                                    if (isEditMode) {
                                        if (draftText != activePage.text) {
                                            onUpdatePageText(activePage.pageNumber, draftText)
                                        }
                                        isEditMode = false
                                    } else {
                                        showDisplaySettings = false
                                        draftText = activePage.text
                                        isEditMode = true
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .testTag("toggle_edit_mode_button"),
                            ) {
                                Icon(
                                    imageVector = if (isEditMode) {
                                        Icons.Rounded.Visibility
                                    } else {
                                        Icons.Rounded.Edit
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isEditMode) {
                                        stringResource(R.string.action_apply_preview)
                                    } else {
                                        stringResource(R.string.action_edit_text)
                                    },
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }

                    // Collapsible Display & Typography Panel (Theme + Font Size + Font Style)
                    AnimatedVisibility(
                        visible = showDisplaySettings && !isEditMode,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        ReaderAppearancePanel(
                            readerTheme = readerTheme,
                            readerFontSizePx = readerFontSizePx,
                            readerFontStyle = readerFontStyle,
                            onReaderThemeChange = onReaderThemeChange,
                            onReaderFontSizeChange = onReaderFontSizeChange,
                            onReaderFontStyleChange = onReaderFontStyleChange,
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 2.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OutlinedButton(
                            onClick = { switchToIndex(safeIndex - 1) },
                            enabled = safeIndex > 0,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("prev_chapter_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBackIos,
                                contentDescription = stringResource(R.string.cd_prev_chapter),
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Prev",
                                maxLines = 1,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                onClick = { chapterMenuExpanded = true },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.testTag("chapter_dropdown_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = activePage.chapterTitle,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = NotoSansTamilFontFamily,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 150.dp),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropDown,
                                        contentDescription = stringResource(R.string.cd_select_chapter),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = chapterMenuExpanded,
                                onDismissRequest = { chapterMenuExpanded = false },
                            ) {
                                pages.forEachIndexed { idx, page ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (page.chapterTitle == "Page ${page.pageNumber}") {
                                                    stringResource(R.string.preview_chapter_label, page.pageNumber)
                                                } else {
                                                    "${page.pageNumber}. ${page.chapterTitle}"
                                                },
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontFamily = NotoSansTamilFontFamily,
                                                ),
                                                fontWeight = if (idx == safeIndex) {
                                                    FontWeight.SemiBold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                                color = if (idx == safeIndex) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        onClick = {
                                            chapterMenuExpanded = false
                                            switchToIndex(idx)
                                        },
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { switchToIndex(safeIndex + 1) },
                            enabled = safeIndex < pages.lastIndex,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("next_chapter_button"),
                        ) {
                            Text(
                                text = "Next",
                                maxLines = 1,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                                contentDescription = stringResource(R.string.cd_next_chapter),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            AnimatedContent(
                targetState = isEditMode && !isReadOnlyViewer,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "preview_edit_switch",
                modifier = Modifier.fillMaxSize(),
            ) { editing ->
                if (editing) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.preview_edit_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = stringResource(R.string.preview_edit_tip),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = NotoSansTamilFontFamily,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.preview_chapter_label,
                                        activePage.pageNumber,
                                    )
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = NotoSansTamilFontFamily,
                                fontSize = readerFontSizePx.coerceIn(14, 22).sp,
                                lineHeight = (readerFontSizePx.coerceIn(14, 22) * 1.65f).sp,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .testTag("edit_page_text_field"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = {
                                    draftText = activePage.text
                                    isEditMode = false
                                },
                                modifier = Modifier.testTag("discard_edit_button"),
                            ) {
                                Text(stringResource(R.string.action_discard))
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            Button(
                                onClick = {
                                    if (draftText != activePage.text) {
                                        onUpdatePageText(activePage.pageNumber, draftText)
                                    }
                                    isEditMode = false
                                },
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                modifier = Modifier.testTag("apply_page_edit_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_apply_preview))
                            }
                        }
                    }
                } else {
                    EpubChapterWebView(
                        htmlContent = renderedHtml,
                        backgroundColorInt = readerTheme.androidBgColor,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(readerTheme.androidBgColor)),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderAppearancePanel(
    readerTheme: ReaderTheme,
    readerFontSizePx: Int,
    readerFontStyle: ReaderFontStyle,
    onReaderThemeChange: (ReaderTheme) -> Unit,
    onReaderFontSizeChange: (Int) -> Unit,
    onReaderFontStyleChange: (ReaderFontStyle) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Theme toggle row
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                val themes = listOf(
                    Triple(
                        ReaderTheme.LIGHT,
                        stringResource(R.string.preview_theme_light),
                        Icons.Rounded.LightMode,
                    ),
                    Triple(
                        ReaderTheme.SEPIA,
                        stringResource(R.string.preview_theme_sepia),
                        Icons.AutoMirrored.Rounded.MenuBook,
                    ),
                    Triple(
                        ReaderTheme.DARK,
                        stringResource(R.string.preview_theme_dark),
                        Icons.Rounded.DarkMode,
                    ),
                )
                themes.forEachIndexed { index, (theme, label, icon) ->
                    SegmentedButton(
                        selected = readerTheme == theme,
                        onClick = { onReaderThemeChange(theme) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = themes.size,
                        ),
                        icon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag("reader_theme_${theme.name.lowercase()}"),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Font size stepper + slider row
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.reader_font_size_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "${readerFontSizePx}px",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = { onReaderFontSizeChange(readerFontSizePx - 1) },
                        enabled = readerFontSizePx > 13,
                        modifier = Modifier.testTag("font_size_decrease_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.cd_decrease_font),
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Slider(
                        value = readerFontSizePx.toFloat(),
                        onValueChange = { onReaderFontSizeChange(it.roundToInt()) },
                        valueRange = 13f..28f,
                        steps = 14,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("font_size_slider"),
                    )

                    FilledTonalIconButton(
                        onClick = { onReaderFontSizeChange(readerFontSizePx + 1) },
                        enabled = readerFontSizePx < 28,
                        modifier = Modifier.testTag("font_size_increase_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.cd_increase_font),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Font style segmented row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.reader_font_style_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val styles = listOf(
                        Triple(
                            ReaderFontStyle.TAMIL_SANS,
                            stringResource(R.string.font_style_tamil_sans),
                            NotoSansTamilFontFamily,
                        ),
                        Triple(
                            ReaderFontStyle.EDITORIAL_SERIF,
                            stringResource(R.string.font_style_serif),
                            PlayfairDisplayFontFamily,
                        ),
                        Triple(
                            ReaderFontStyle.CLEAN_SANS,
                            stringResource(R.string.font_style_clean_sans),
                            PlusJakartaSansFontFamily,
                        ),
                    )
                    styles.forEachIndexed { index, (style, label, previewFont) ->
                        SegmentedButton(
                            selected = readerFontStyle == style,
                            onClick = { onReaderFontStyleChange(style) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = styles.size,
                            ),
                            modifier = Modifier.testTag("font_style_${style.id}"),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = previewFont,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EpubChapterWebView(
    htmlContent: String,
    backgroundColorInt: Int,
    modifier: Modifier = Modifier,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier.testTag("epub_preview_webview"),
        factory = { context ->
            WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportZoom(true)
                    loadWithOverviewMode = true
                    useWideViewPort = false
                    defaultTextEncodingName = "UTF-8"
                }
                setBackgroundColor(backgroundColorInt)
                isVerticalScrollBarEnabled = true
                webViewRef = this
            }
        },
        update = { webView ->
            webView.setBackgroundColor(backgroundColorInt)
            // Avoid reloading identically rendered HTML on unrelated recompositions.
            val newTag = htmlContent.hashCode()
            if (webView.tag != newTag) {
                webView.tag = newTag
                webView.loadDataWithBaseURL(
                    "file:///android_res/",
                    htmlContent,
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        },
    )
}
