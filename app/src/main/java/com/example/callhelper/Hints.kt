package com.example.callhelper

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Suggests what you might say next, in YOUR language, using the Claude API.
 * Needs ANTHROPIC_API_KEY in local.properties. Returns null on any failure so the
 * caller can fall back to scripted hints.
 *
 * NOTE: a key inside an APK can be extracted. Fine for personal use; for sharing the
 * app, send this request through your own small server instead.
 */
object Hints {
    private const val MODEL = "claude-haiku-5-5"

    suspend fun suggest(
        scenario: Scenario,
        customGoal: String,
        mine: Lang,
        theirs: Lang,
        history: List<Bubble>,
    ): List<String>? {
        val key = BuildConfig.ANTHROPIC_API_KEY
        if (key.isBlank()) return null
        val goal = if (scenario.title == "Custom") customGoal.ifBlank { scenario.goal } else scenario.goal
        val transcript = history.takeLast(10).joinToString("\n") {
            (if (it.mine) "Me: " else "Them: ") + it.translated.ifBlank { it.original }
        }
        val prompt = """
            I am on a phone call in ${theirs.name}. I speak ${mine.name}. My goal: $goal.
            Conversation so far (in ${mine.name}):
            $transcript

            Suggest 3 short things I could say next. Write them in ${mine.name}.
            Reply with ONLY a JSON array of 3 strings.
        """.trimIndent()

        return withContext(Dispatchers.IO) {
            try {
                val body = JSONObject()
                    .put("model", MODEL)
                    .put("max_tokens", 300)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
                val conn = (URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("content-type", "application/json")
                    setRequestProperty("x-api-key", key)
                    setRequestProperty("anthropic-version", "2023-06-01")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                if (conn.responseCode !in 200..299) return@withContext null
                val text = JSONObject(conn.inputStream.bufferedReader().readText())
                    .getJSONArray("content").getJSONObject(0).getString("text")
                val arr = JSONArray(text.substring(text.indexOf('['), text.lastIndexOf(']') + 1))
                List(arr.length()) { arr.getString(it) }.take(3)
            } catch (e: Exception) {
                null
            }
        }
    }
}
