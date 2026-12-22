package com.englishloop.app.data

import android.content.Context
import com.englishloop.app.model.SentenceItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists user sentences locally in SharedPreferences as JSON.
 * Keeps zero external dependencies while remaining easy to swap for Room later.
 */
class SentenceRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSentences(): List<SentenceItem> {
        val raw = prefs.getString(KEY_SENTENCES, null)
        if (raw == null) {
            val defaults = defaultStarterSentences()
            saveSentences(defaults)
            return defaults
        }
        return parseJson(raw)
    }

    fun saveSentences(items: List<SentenceItem>) {
        val array = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("englishText", item.englishText)
                put("meaningText", item.meaningText)
                put("practicedCount", item.practicedCount)
                put("createdAt", item.createdAt)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_SENTENCES, array.toString()).apply()
    }

    private fun parseJson(raw: String): List<SentenceItem> {
        val result = mutableListOf<SentenceItem>()
        val array = JSONArray(raw)
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                SentenceItem(
                    id = obj.getString("id"),
                    englishText = obj.getString("englishText"),
                    meaningText = obj.optString("meaningText", ""),
                    practicedCount = obj.optInt("practicedCount", 0),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
        return result
    }

    fun getSelectedVoiceName(): String? = prefs.getString(KEY_SELECTED_VOICE, null)

    fun saveSelectedVoiceName(voiceName: String) {
        prefs.edit().putString(KEY_SELECTED_VOICE, voiceName).apply()
    }

    fun getRepeatCount(): Int = prefs.getInt(KEY_REPEAT_COUNT, 5)

    fun saveRepeatCount(count: Int) {
        prefs.edit().putInt(KEY_REPEAT_COUNT, count).apply()
    }

    fun getGapSeconds(): Int = prefs.getInt(KEY_GAP_SECONDS, 2)

    fun saveGapSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_GAP_SECONDS, seconds).apply()
    }

    fun getSpeechRate(): Float = prefs.getFloat(KEY_SPEECH_RATE, 1.0f)

    fun saveSpeechRate(rate: Float) {
        prefs.edit().putFloat(KEY_SPEECH_RATE, rate).apply()
    }

    fun getUseGeminiVoice(): Boolean = prefs.getBoolean(KEY_USE_GEMINI_VOICE, false)

    fun saveUseGeminiVoice(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_GEMINI_VOICE, enabled).apply()
    }

    fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "") ?: ""

    fun saveGeminiApiKey(apiKey: String) {
        prefs.edit().putString(KEY_GEMINI_API_KEY, apiKey.trim()).apply()
    }

    fun getGeminiVoiceName(): String = prefs.getString(KEY_GEMINI_VOICE_NAME, "Kore") ?: "Kore"

    fun saveGeminiVoiceName(voiceName: String) {
        prefs.edit().putString(KEY_GEMINI_VOICE_NAME, voiceName).apply()
    }

    private fun defaultStarterSentences(): List<SentenceItem> = listOf(
        SentenceItem(
            englishText = "Could you please repeat that a little slower?",
            meaningText = "Kya aap kripya ise thoda dheere dohra sakte hain?"
        ),
        SentenceItem(
            englishText = "I am working on improving my English every day.",
            meaningText = "Main roz apni English sudharne par kaam kar raha hoon."
        ),
        SentenceItem(
            englishText = "That makes complete sense, thank you for explaining.",
            meaningText = "Yeh bilkul samajh aata hai, samjhane ke liye shukriya."
        )
    )

    companion object {
        private const val PREFS_NAME = "english_loop_prefs"
        private const val KEY_SENTENCES = "saved_sentences"
        private const val KEY_SELECTED_VOICE = "selected_voice_name"
        private const val KEY_REPEAT_COUNT = "repeat_count"
        private const val KEY_GAP_SECONDS = "gap_seconds"
        private const val KEY_SPEECH_RATE = "speech_rate"
        private const val KEY_USE_GEMINI_VOICE = "use_gemini_voice"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_VOICE_NAME = "gemini_voice_name"
    }
}
