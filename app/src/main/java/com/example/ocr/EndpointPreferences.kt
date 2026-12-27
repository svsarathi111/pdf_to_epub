package com.example.ocr

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.converterDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "converter_settings"
)

data class ConverterSettings(
    val engineMode: OcrEngineMode = OcrEngineMode.OFFLINE_TESSERACT,
    val language: OcrLanguage = OcrLanguage.TAMIL,
    val endpointUrl: String = "",
    val apiKey: String = "",
)

/**
 * Persists OCR engine mode, language preference, and Online AI endpoint settings via DataStore.
 */
class EndpointPreferences(private val context: Context) {

    val settingsFlow: Flow<ConverterSettings> = context.converterDataStore.data.map { prefs ->
        ConverterSettings(
            engineMode = OcrEngineMode.fromId(prefs[KEY_ENGINE_MODE]),
            language = OcrLanguage.fromCode(prefs[KEY_LANGUAGE]),
            endpointUrl = prefs[KEY_ENDPOINT_URL].orEmpty(),
            apiKey = prefs[KEY_API_KEY].orEmpty(),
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

    companion object {
        private val KEY_ENGINE_MODE = stringPreferencesKey("engine_mode")
        private val KEY_LANGUAGE = stringPreferencesKey("ocr_language")
        private val KEY_ENDPOINT_URL = stringPreferencesKey("endpoint_url")
        private val KEY_API_KEY = stringPreferencesKey("api_key")
    }
}
