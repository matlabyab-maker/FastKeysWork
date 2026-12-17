package com.fastkeyswork

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

/** Small HTTP client for the shared Cloudflare AI Central Service. */
object FastKeysAiClient {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun requestSuggestions(
        endpoint: String,
        text: String,
        callback: (Result<List<String>>) -> Unit
    ) {
        executor.execute {
            val result = runCatching {
                require(endpoint.startsWith("https://")) { "آدرس Worker باید با https:// شروع شود." }
                val base = endpoint.trimEnd('/')
                val apiEndpoint = if (base.endsWith("/v1/ai")) base else "$base/v1/ai"
                val connection = (URL(apiEndpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 9000
                    readTimeout = 16000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val body = JSONObject()
                        .put("project", "fastkeyswork")
                        .put("task", "keyboard_suggestions")
                        .put("input", text.takeLast(240))
                        .put("language", "auto")
                    connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val responseText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        val message = runCatching { JSONObject(responseText).optString("error") }.getOrNull()
                        error(message?.takeIf { it.isNotBlank() } ?: "خطای سرور: HTTP $code")
                    }
                    val json = JSONObject(responseText)
                    if (!json.optBoolean("ok", false)) error(json.optString("error", "پاسخ نامعتبر سرور"))
                    val array: JSONArray = json.optJSONArray("suggestions") ?: JSONArray()
                    val suggestions = (0 until array.length())
                        .map { array.optString(it).trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .take(3)
                    if (suggestions.isEmpty()) error("مدل پیشنهادی برنگرداند.")
                    suggestions
                } finally {
                    connection.disconnect()
                }
            }
            mainHandler.post { callback(result) }
        }
    }
}
