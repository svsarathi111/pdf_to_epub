package com.example.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

data class EndpointTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val message: String,
)

/**
 * Online OCR engine that sends each rendered page bitmap as a Base64-encoded JPEG
 * inside a JSON POST payload {"image": "<base64>", "language": "<code >"} to a
 * user-configurable endpoint (e.g., Google Colab via Ngrok, Cloudflare Tunnel, or Gradio API).
 */
class RemoteAiOcrEngine(
    private val endpointUrlProvider: () -> String,
    private val apiKeyProvider: () -> String,
    private val client: OkHttpClient = defaultOkHttpClient(),
) : PageOcrEngine {

    override suspend fun extractText(bitmap: Bitmap, language: OcrLanguage): String =
        withContext(Dispatchers.IO) {
            val url = validateAndNormalizeUrl(endpointUrlProvider())
            val apiKey = apiKeyProvider().trim()
            val base64Image = encodeBitmapToBase64Jpeg(bitmap)

            val payload = JSONObject().apply {
                put("image", base64Image)
                put("language", language.code)
            }.toString()

            val requestBuilder = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "application/json")

            if (apiKey.isNotEmpty()) {
                requestBuilder.header("Authorization", "Bearer $apiKey")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverDetail = extractErrorMessage(rawBody)
                    val friendly = when (response.code) {
                        401, 403 -> "Authentication failed (HTTP ${response.code}). Check your Bearer API Key."
                        404 -> "Endpoint not found (HTTP 404). Verify the server path."
                        429 -> "Rate limited by remote server (HTTP 429). Try again shortly."
                        in 500..599 -> "Remote server error (HTTP ${response.code})."
                        else -> "Request failed with HTTP ${response.code}."
                    }
                    throw IOException(
                        if (serverDetail.isNullOrBlank()) friendly else "$friendly $serverDetail"
                    )
                }

                parseExtractedText(rawBody)
            }
        }

    suspend fun testConnection(
        rawUrl: String,
        rawApiKey: String,
        language: OcrLanguage,
    ): EndpointTestResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        try {
            val url = validateAndNormalizeUrl(rawUrl)
            val apiKey = rawApiKey.trim()

            // Send a tiny white test image matching the exact OCR POST contract.
            val probeBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            val base64Probe = try {
                Canvas(probeBitmap).drawColor(Color.WHITE)
                encodeBitmapToBase64Jpeg(probeBitmap, quality = 70)
            } finally {
                probeBitmap.recycle()
            }

            val payload = JSONObject().apply {
                put("image", base64Probe)
                put("language", language.code)
            }.toString()

            val requestBuilder = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "application/json")

            if (apiKey.isNotEmpty()) {
                requestBuilder.header("Authorization", "Bearer $apiKey")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val latency = System.currentTimeMillis() - startMs
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = extractErrorMessage(rawBody)
                    val msg = if (detail.isNullOrBlank()) {
                        "Server responded with HTTP ${response.code}."
                    } else {
                        "HTTP ${response.code}: $detail"
                    }
                    return@withContext EndpointTestResult(
                        success = false,
                        latencyMs = latency,
                        message = msg,
                    )
                }

                // Confirm response contains valid JSON with "text" field.
                val hasTextKey = try {
                    val json = JSONObject(rawBody)
                    json.has("text")
                } catch (_: JSONException) {
                    false
                }

                if (!hasTextKey) {
                    return@withContext EndpointTestResult(
                        success = false,
                        latencyMs = latency,
                        message = "Connected (${latency}ms), but response JSON is missing the \"text\" field.",
                    )
                }

                EndpointTestResult(
                    success = true,
                    latencyMs = latency,
                    message = "Endpoint ready — responded in ${latency}ms.",
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - startMs
            EndpointTestResult(
                success = false,
                latencyMs = latency,
                message = e.message ?: "Unable to reach the configured endpoint.",
            )
        }
    }

    private fun encodeBitmapToBase64Jpeg(bitmap: Bitmap, quality: Int = 85): String {
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    private fun parseExtractedText(rawBody: String): String {
        if (rawBody.isBlank()) {
            throw IOException("Remote endpoint returned an empty response.")
        }
        val json = try {
            JSONObject(rawBody)
        } catch (e: JSONException) {
            throw IOException("Remote endpoint did not return valid JSON.", e)
        }

        if (!json.has("text")) {
            throw IOException("Response JSON is missing the required \"text\" field.")
        }
        return json.optString("text", "").trim()
    }

    private fun extractErrorMessage(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        return try {
            val json = JSONObject(rawBody)
            listOf("error", "detail", "message")
                .firstNotNullOfOrNull { key -> json.optString(key).takeIf { it.isNotBlank() } }
        } catch (_: JSONException) {
            rawBody.take(140).trim().takeIf { it.isNotEmpty() }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun validateAndNormalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                throw IllegalArgumentException("Enter a valid Endpoint URL before using Online AI mode.")
            }
            val parsed = try {
                URI(trimmed)
            } catch (e: Exception) {
                throw IllegalArgumentException("Endpoint URL is malformed.", e)
            }
            val scheme = parsed.scheme?.lowercase()
            if (scheme != "https" && scheme != "http") {
                throw IllegalArgumentException("Endpoint URL must start with https:// or http://.")
            }
            if (parsed.host.isNullOrBlank()) {
                throw IllegalArgumentException("Endpoint URL must include a valid host name.")
            }
            return trimmed
        }

        fun defaultOkHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .build()
    }
}
