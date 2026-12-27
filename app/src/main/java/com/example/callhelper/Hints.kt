package com.example.callhelper

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Optional AI reply hints from the Claude API, using the key the user saved in Settings. */
object Hints {
    private const val MODEL = "claude-haiku-5-5"

    class HintError(message: String) : Exception(message)

    suspend fun suggest(key: String, goal: String, mine: Lang, theirs: Lang, history: List<Bubble>): List<String> {
        val transcript = history.takeLast(10).joinToString("\n") {
            if (it.mine) "Me: ${it.original}" else "Them: ${it.translated}"
        }
        val text = ask(
            key, 300,
            """
            I am on a phone call. The other person speaks ${theirs.name}, I speak ${mine.name}. My goal: $goal
            Conversation so far, in ${mine.name}:
            $transcript

            Suggest 3 short, natural things I could say next. Write them in ${mine.name}.
            If you need a personal detail I have not given, write … in its place.
            Reply with ONLY a JSON array of 3 strings.
            """.trimIndent()
        )
        try {
            val arr = JSONArray(text.substring(text.indexOf('['), text.lastIndexOf(']') + 1))
            return List(arr.length()) { arr.getString(it) }.filter { it.isNotBlank() }.take(3)
        } catch (e: Exception) {
            throw HintError("the reply could not be read")
        }
    }

    /** Returns null when the key works, otherwise a short reason. */
    suspend fun check(key: String): String? = try {
        ask(key, 5, "Say OK"); null
    } catch (e: HintError) { e.message }

    internal suspend fun ask(key: String, maxTokens: Int, prompt: String): String = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", maxTokens)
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
            when (val code = conn.responseCode) {
                in 200..299 -> {
                    val content = JSONObject(conn.inputStream.bufferedReader().readText()).getJSONArray("content")
                    (0 until content.length()).map { content.getJSONObject(it) }
                        .filter { it.optString("type") == "text" }.joinToString("") { it.getString("text") }
                }
                401, 403 -> throw HintError("the API key was rejected")
                429 -> throw HintError("the API limit was reached")
                else -> throw HintError("the API returned error $code")
            }
        } catch (e: IOException) {
            throw HintError("no internet connection")
        } catch (e: IllegalArgumentException) {
            throw HintError("the API key has invalid characters")
        }
    }
}
