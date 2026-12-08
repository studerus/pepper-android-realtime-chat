package ch.fhnw.pepper_realtime.tools.information

import android.util.Log
import ch.fhnw.pepper_realtime.network.HttpClientManager
import ch.fhnw.pepper_realtime.tools.ApiKeyRequirement
import ch.fhnw.pepper_realtime.tools.ApiKeyType
import ch.fhnw.pepper_realtime.tools.Tool
import ch.fhnw.pepper_realtime.tools.ToolContext
import ch.fhnw.pepper_realtime.tools.withHttpCall
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tool for searching the internet using Gemini with Google Search grounding.
 * Provides real-time information for providers without built-in web search.
 */
class SearchInternetTool : Tool {

    companion object {
        private const val TAG = "SearchInternetTool"
        internal const val SEARCH_MODEL = "gemini-3.5-flash-lite"
        private const val ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/$SEARCH_MODEL:generateContent"
        private const val SYSTEM_INSTRUCTION =
            "You are a web search backend for a voice assistant. " +
                "Use Google Search to answer the query accurately, factually, and concisely in 2-4 sentences " +
                "in the language of the query. Include specific dates, numbers, or names when relevant. " +
                "Plain text only, no markdown."
        private const val FALLBACK_ANSWER = "Sorry, I couldn't find any information about that."
    }

    override fun getName(): String = "search_internet"

    override fun getDefinition(): JSONObject {
        return JSONObject().apply {
            put("type", "function")
            put("name", getName())
            put("description", "Searches the internet for facts, information, or people that you cannot answer from memory. Always respond to the user before you perform the function. Always first tell the user to wait a moment and then immediately perform the function.")

            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put("query", JSONObject()
                        .put("type", "string")
                        .put("description", "The search query"))
                })
                put("required", JSONArray().put("query"))
            })
        }
    }

    override fun execute(args: JSONObject, context: ToolContext): String {
        val query = args.optString("query", "").trim()
        if (query.isEmpty()) {
            return JSONObject().put("error", "Missing required parameter: query").toString()
        }

        if (!context.apiKeyManager.isInternetSearchAvailable()) {
            return JSONObject().put("error", context.apiKeyManager.searchSetupMessage).toString()
        }

        val apiKey = context.apiKeyManager.googleApiKey
        val client = HttpClientManager.getInstance().getQuickApiClient()
        val payload = buildRequestPayload(query)
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(ENDPOINT)
            .post(body)
            .addHeader("Content-Type", "application/json")
            .addHeader("x-goog-api-key", apiKey)
            .build()

        return try {
            context.withHttpCall(client.newCall(request)) { response ->
                if (!response.isSuccessful) {
                    return JSONObject().put("error", "Internet search failed: HTTP ${response.code}").toString()
                }

                val responseBody = response.body
                    ?: return JSONObject().put("error", "Internet search failed: Empty response body").toString()

                JSONObject().put("answer", searchAnswer(JSONObject(responseBody.string()))).toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in internet search", e)
            JSONObject().put("error", e.message ?: "Failed to search internet").toString()
        }
    }

    override val apiKeyRequirement = ApiKeyRequirement.Required(ApiKeyType.GOOGLE)

    internal fun buildRequestPayload(query: String): JSONObject {
        return JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_INSTRUCTION)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", query)))
            }))
            put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            put("generationConfig", JSONObject().apply {
                put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
                put("maxOutputTokens", 512)
            })
        }
    }

    internal fun searchAnswer(data: JSONObject): String {
        val candidates = data.optJSONArray("candidates") ?: return FALLBACK_ANSWER
        for (c in 0 until candidates.length()) {
            val parts = candidates.optJSONObject(c)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: continue
            val textParts = mutableListOf<String>()
            for (p in 0 until parts.length()) {
                val part = parts.optJSONObject(p) ?: continue
                if (part.optBoolean("thought", false)) continue
                val text = (part.opt("text") as? String)?.trim()
                if (!text.isNullOrEmpty()) textParts.add(text)
            }
            if (textParts.isNotEmpty()) return textParts.joinToString(" ")
        }
        return FALLBACK_ANSWER
    }
}
