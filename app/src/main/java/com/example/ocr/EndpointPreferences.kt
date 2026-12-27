package com.example.ocr

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.converterDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "converter_settings"
)

enum class ReaderFontStyle(
    val id: String,
    val cssFontFamily: String,
) {
    TAMIL_SANS(
        id = "tamil_sans",
        cssFontFamily = "\"BundledNotoTamil\", \"Noto Sans Tamil\", \"Plus Jakarta Sans\", sans-serif",
    ),
    EDITORIAL_SERIF(
        id = "editorial_serif",
        cssFontFamily = "\"BundledPlayfair\", \"Playfair Display\", \"BundledNotoTamil\", \"Georgia\", serif",
    ),
    CLEAN_SANS(
        id = "clean_sans",
        cssFontFamily = "\"BundledJakarta\", \"Plus Jakarta Sans\", \"BundledNotoTamil\", system-ui, sans-serif",
    ),
    ;

    companion object {
        fun fromId(id: String?): ReaderFontStyle =
            entries.firstOrNull { it.id == id } ?: TAMIL_SANS
    }
}

data class ConverterSettings(
    val engineMode: OcrEngineMode = OcrEngineMode.OFFLINE_TESSERACT,
    val language: OcrLanguage = OcrLanguage.TAMIL,
    val endpointUrl: String = "",
    val apiKey: String = "",
    val readerThemeId: String = "LIGHT",
    val readerFontSizePx: Int = 17,
    val readerFontStyle: ReaderFontStyle = ReaderFontStyle.TAMIL_SANS,
)

/**
 * Persists OCR engine mode, language preference, Online AI endpoint settings,
 * and EPUB reader typography preferences via DataStore.
 */
class EndpointPreferences(private val context: Context) {

    val settingsFlow: Flow<ConverterSettings> = context.converterDataStore.data.map { prefs ->
        ConverterSettings(
            engineMode = OcrEngineMode.fromId(prefs[KEY_ENGINE_MODE]),
            language = OcrLanguage.fromCode(prefs[KEY_LANGUAGE]),
            endpointUrl = prefs[KEY_ENDPOINT_URL].orEmpty(),
            apiKey = prefs[KEY_API_KEY].orEmpty(),
            readerThemeId = prefs[KEY_READER_THEME] ?: "LIGHT",
            readerFontSizePx = (prefs[KEY_READER_FONT_SIZE] ?: 17).coerceIn(13, 28),
            readerFontStyle = ReaderFontStyle.fromId(prefs[KEY_READER_FONT_STYLE]),
        )
    }

    suspend fun saveEngineMode(mode: OcrEngineMode) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_ENGINE_MODE] = mode.id
        }
    }

    suspend fun saveLanguage(language: OcrLanguage) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = language.code
        }
    }

    suspend fun saveEndpointUrl(url: String) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_ENDPOINT_URL] = url.trim()
        }
    }

    suspend fun saveApiKey(apiKey: String) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_API_KEY] = apiKey.trim()
        }
    }

    suspend fun saveReaderTheme(themeId: String) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_READER_THEME] = themeId
        }
    }

    suspend fun saveReaderFontSize(sizePx: Int) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_READER_FONT_SIZE] = sizePx.coerceIn(13, 28)
        }
    }

    suspend fun saveReaderFontStyle(style: ReaderFontStyle) {
        context.converterDataStore.edit { prefs ->
            prefs[KEY_READER_FONT_STYLE] = style.id
        }
    }

    companion object {
        private val KEY_ENGINE_MODE = stringPreferencesKey("engine_mode")
        private val KEY_LANGUAGE = stringPreferencesKey("ocr_language")
        private val KEY_ENDPOINT_URL = stringPreferencesKey("endpoint_url")
        private val KEY_API_KEY = stringPreferencesKey("api_key")
        private val KEY_READER_THEME = stringPreferencesKey("reader_theme")
        private val KEY_READER_FONT_SIZE = intPreferencesKey("reader_font_size")
        private val KEY_READER_FONT_STYLE = stringPreferencesKey("reader_font_style")
    }
}
