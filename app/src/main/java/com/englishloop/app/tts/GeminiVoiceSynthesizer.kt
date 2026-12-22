package com.englishloop.app.tts

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

data class GeminiVoicePreset(
    val id: String,
    val label: String
)

sealed class GeminiSynthResult {
    data class Success(val wavFile: File) : GeminiSynthResult()
    data class Failure(val message: String) : GeminiSynthResult()
}

/**
 * Generates and locally caches WAV audio using Google's Gemini TTS API
 * so repeated practice of a sentence plays instantly offline after the first play.
 */
class GeminiVoiceSynthesizer(context: Context) {

    private val audioCacheDir = File(context.applicationContext.filesDir, "gemini_audio").apply {
        if (!exists()) mkdirs()
    }

    suspend fun getOrFetchWav(
        text: String,
        voiceName: String,
        apiKey: String
    ): GeminiSynthResult = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        val cleanKey = apiKey.trim()
        if (cleanText.isEmpty()) {
            return@withContext GeminiSynthResult.Failure("Sentence is empty.")
        }
        if (cleanKey.isEmpty()) {
            return@withContext GeminiSynthResult.Failure("Gemini API key is missing.")
        }

        val cacheFile = File(audioCacheDir, "gemini_${sha256("$voiceName|$cleanText")}.wav")
        if (cacheFile.exists() && cacheFile.length() > 44L) {
            return@withContext GeminiSynthResult.Success(cacheFile)
        }

        // Primary: Gemini 3.8 Flash-Lite TTS Interactions API
        val primary = callInteractionsApi(cleanText, voiceName, cleanKey, "gemini-3.8-flash-lite-tts")
        val audioBytes = when (primary) {
            is ApiResponse.Audio -> primary.bytes
            is ApiResponse.HttpFailure -> {
                if (primary.code == 404 || primary.code == 400) {
                    // Fallback to Gemini 2.5 Flash Preview TTS via generateContent
                    when (val fallback = callGenerateContentTts(cleanText, voiceName, cleanKey, "gemini-2.5-flash-preview-tts")) {
                        is ApiResponse.Audio -> fallback.bytes
                        is ApiResponse.HttpFailure -> return@withContext GeminiSynthResult.Failure(fallback.message)
                    }
                } else {
                    return@withContext GeminiSynthResult.Failure(primary.message)
                }
            }
        }

        val wavBytes = ensureWavHeader(audioBytes)
        val tempFile = File(audioCacheDir, "${cacheFile.name}.tmp")
        FileOutputStream(tempFile).use { out ->
            out.write(wavBytes)
        }
        if (!tempFile.renameTo(cacheFile)) {
            tempFile.copyTo(cacheFile, overwrite = true)
            tempFile.delete()
        }

        GeminiSynthResult.Success(cacheFile)
    }

    private sealed class ApiResponse {
        data class Audio(val bytes: ByteArray) : ApiResponse()
        data class HttpFailure(val code: Int, val message: String) : ApiResponse()
    }

    private fun callInteractionsApi(
        text: String,
        voiceName: String,
        apiKey: String,
        model: String
    ): ApiResponse {
        val payload = JSONObject().apply {
            put("model", model)
            put(
                "input",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "user_input")
                        put(
                            "content",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("type", "text")
                                    put("text", text)
                                    put(
                                        "annotations",
                                        JSONArray().put(
                                            JSONObject().apply {
                                                put("type", "speech_metadata")
                                                put("style", "clear, warm, natural conversational English")
                                            }
                                        )
                                    )
                                }
                            )
                        )
                    }
                )
            )
            put(
                "response_format",
                JSONObject().apply {
                    put("type", "audio")
                    put("mime_type", "audio/wav")
                }
            )
            put(
                "generation_config",
                JSONObject().apply {
                    put(
                        "speech_config",
                        JSONArray().put(
                            JSONObject().apply {
                                put("voice", voiceName)
                            }
                        )
                    )
                }
            )
        }

        return executePostJson(
            urlString = "https://generativelanguage.googleapis.com/v1beta/interactions",
            apiKey = apiKey,
            payload = payload
        ) { responseJson ->
            var base64Audio: String? = null
            val steps = responseJson.optJSONArray("steps")
            if (steps != null) {
                for (i in steps.length() - 1 downTo 0) {
                    val step = steps.optJSONObject(i) ?: continue
                    if (step.optString("type") == "model_output") {
                        val contents = step.optJSONArray("content") ?: continue
                        for (j in 0 until contents.length()) {
                            val item = contents.optJSONObject(j) ?: continue
                            if (item.optString("type") == "audio") {
                                val data = item.optString("data")
                                if (data.isNotBlank()) {
                                    base64Audio = data
                                    break
                                }
                            }
                        }
                        if (base64Audio != null) break
                    }
                }
            }
            if (base64Audio == null) {
                base64Audio = responseJson.optJSONObject("output_audio")?.optString("data")
            }
            base64Audio
        }
    }

    private fun callGenerateContentTts(
        text: String,
        voiceName: String,
        apiKey: String,
        model: String
    ): ApiResponse {
        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("text", text)
                                }
                            )
                        )
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put(
                        "speechConfig",
                        JSONObject().apply {
                            put(
                                "voiceConfig",
                                JSONObject().apply {
                                    put(
                                        "prebuiltVoiceConfig",
                                        JSONObject().apply {
                                            put("voiceName", voiceName)
                                        }
                                    )
                                }
                            )
                        }
                    )
                }
            )
        }

        return executePostJson(
            urlString = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            apiKey = apiKey,
            payload = payload
        ) { responseJson ->
            var base64Audio: String? = null
            val candidates = responseJson.optJSONArray("candidates")
            val parts = candidates?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val data = inlineData.optString("data")
                    if (data.isNotBlank()) {
                        base64Audio = data
                        break
                    }
                }
            }
            base64Audio
        }
    }

    private fun executePostJson(
        urlString: String,
        apiKey: String,
        payload: JSONObject,
        extractBase64Audio: (JSONObject) -> String?
    ): ApiResponse {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            conn.outputStream.use { out ->
                out.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val apiMsg = try {
                    JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                } catch (_: Exception) {
                    ""
                }
                val friendly = when {
                    code == 400 || code == 401 || code == 403 ->
                        "Invalid or unauthorized Gemini API key ($code). ${apiMsg.take(120)}"
                    code == 429 ->
                        "Gemini API quota/rate limit reached (429). Try again shortly."
                    else ->
                        "Gemini API error ($code). ${apiMsg.take(120)}"
                }
                return ApiResponse.HttpFailure(code, friendly.trim())
            }

            val json = JSONObject(body)
            val base64Audio = extractBase64Audio(json)
            if (base64Audio.isNullOrBlank()) {
                return ApiResponse.HttpFailure(500, "Gemini response did not contain audio data.")
            }

            val decoded = Base64.decode(base64Audio, Base64.DEFAULT)
            ApiResponse.Audio(decoded)
        } catch (e: Exception) {
            ApiResponse.HttpFailure(-1, "Network error: ${e.message ?: "Unable to reach Gemini API"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun ensureWavHeader(bytes: ByteArray): ByteArray {
        val hasRiffHeader = bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()

        if (hasRiffHeader) return bytes

        // Wrap raw 24 kHz 16-bit mono linear PCM into a standard WAV container
        val sampleRate = 24000
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = bytes.size
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1.toShort()) // AudioFormat = PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        return ByteArrayOutputStream(44 + dataSize).apply {
            write(header)
            write(bytes)
        }.toByteArray()
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    companion object {
        val GEMINI_VOICES = listOf(
            GeminiVoicePreset("Kore", "Kore • Clear & Natural"),
            GeminiVoicePreset("Aoede", "Aoede • Breezy & Conversational"),
            GeminiVoicePreset("Zephyr", "Zephyr • Bright & Friendly"),
            GeminiVoicePreset("Puck", "Puck • Upbeat & Expressive"),
            GeminiVoicePreset("Sulafat", "Sulafat • Warm & Calm"),
            GeminiVoicePreset("Charon", "Charon • Steady & Informative"),
            GeminiVoicePreset("Leda", "Leda • Youthful & Light"),
            GeminiVoicePreset("Orus", "Orus • Deep & Confident"),
            GeminiVoicePreset("Achird", "Achird • Friendly & Casual")
        )
    }
}
