package com.looni.assistant

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** مغز هوشمند لونی: برای سوال‌های آزاد از Claude API استفاده می‌کند. */
class AiBrain(private val prefs: SharedPreferences) {

    private val history = JSONArray()

    suspend fun ask(question: String): String = withContext(Dispatchers.IO) {
        val key = prefs.getString("api_key", "").orEmpty()
        if (key.isBlank()) {
            return@withContext "برای پاسخ به سوال‌های آزاد، کلید API را از دکمه تنظیمات وارد کنید."
        }
        val model = prefs.getString("model", "claude-sonnet-5-5").orEmpty()

        history.put(JSONObject().put("role", "user").put("content", question))
        while (history.length() > 12) { history.remove(0); history.remove(0) }

        try {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", 400)
                .put("system", "تو لونی هستی، دستیار صوتی فارسی‌زبان روی گوشی. کوتاه، دوستانه و روان جواب بده (حداکثر سه جمله) چون پاسخ بلند خوانده می‌شود.")
                .put("messages", history)

            val conn = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("content-type", "application/json")
                setRequestProperty("x-api-key", key)
                setRequestProperty("anthropic-version", "2023-06-01")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }

            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                .bufferedReader().use { it.readText() }

            if (code !in 200..299) {
                history.remove(history.length() - 1)
                return@withContext "خطا از سرور هوش مصنوعی ($code). کلید API و اینترنت را بررسی کنید."
            }
            val answer = JSONObject(text).getJSONArray("content").getJSONObject(0).getString("text")
            history.put(JSONObject().put("role", "assistant").put("content", answer))
            answer
        } catch (e: Exception) {
            history.remove(history.length() - 1)
            "اتصال به اینترنت برقرار نشد."
        }
    }
}
