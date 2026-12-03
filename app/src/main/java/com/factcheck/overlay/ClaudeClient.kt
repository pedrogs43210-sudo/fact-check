package com.factcheck.overlay

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Calls the Claude Messages API with the web search tool.
 * Blocking: always call from a background thread.
 */
object ClaudeClient {
    private const val ENDPOINT = "https://api.anthropic.com/v1/messages"
    private const val MAX_IMAGES = 20

    fun check(ctx: Context, texts: List<String>, images: List<File>): CheckResult {
        val key = Prefs.apiKey(ctx)
        if (key.isBlank()) throw FactCheckException("Add your Anthropic API key in the Fact Check app first.")
        val cleanTexts = texts.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanTexts.isEmpty() && images.isEmpty()) throw FactCheckException("There was nothing to check.")
        val model = Prefs.model(ctx)

        val content = JSONArray()
        var imageCount = 0
        for (img in images) {
            for (jpeg in ImageUtil.prepare(img)) {
                if (imageCount >= MAX_IMAGES) break
                content.put(
                    JSONObject()
                        .put("type", "image")
                        .put(
                            "source", JSONObject()
                                .put("type", "base64")
                                .put("media_type", "image/jpeg")
                                .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))
                        )
                )
                imageCount++
            }
        }
        content.put(JSONObject().put("type", "text").put("text", userText(cleanTexts, imageCount)))

        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", content))
        val tools = JSONArray().put(
            JSONObject()
                .put("type", "web_search_20250305")
                .put("name", "web_search")
                .put("max_uses", 5)
        )

        val answer = StringBuilder()
        val citations = LinkedHashMap<String, String>()
        var inputTokens = 0L
        var outputTokens = 0L
        var searches = 0

        // A long search turn can come back as "pause_turn"; send it back unchanged to let it continue.
        for (round in 0 until 5) {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", 3000)
                .put("system", systemPrompt(ctx))
                .put("messages", messages)
                .put("tools", tools)
            val resp = post(key, body)

            val usage = resp.optJSONObject("usage")
            if (usage != null) {
                inputTokens += usage.optLong("input_tokens") +
                    usage.optLong("cache_read_input_tokens") +
                    usage.optLong("cache_creation_input_tokens")
                outputTokens += usage.optLong("output_tokens")
                searches += usage.optJSONObject("server_tool_use")?.optInt("web_search_requests") ?: 0
            }

            val blocks = resp.optJSONArray("content") ?: JSONArray()
            for (i in 0 until blocks.length()) {
                val b = blocks.optJSONObject(i) ?: continue
                if (b.optString("type") != "text") continue
                answer.append(b.optString("text"))
                val cites = b.optJSONArray("citations") ?: continue
                for (j in 0 until cites.length()) {
                    val c = cites.optJSONObject(j) ?: continue
                    val url = c.optString("url")
                    if (url.startsWith("http") && !citations.containsKey(url)) citations[url] = c.optString("title")
                }
            }

            if (resp.optString("stop_reason") == "pause_turn") {
                messages.put(JSONObject().put("role", "assistant").put("content", blocks))
                continue
            }
            break
        }

        // List prices per million tokens (input, output); web search is $10 per 1,000 searches.
        val price = if (model.contains("sonnet")) Pair(2.0, 10.0) else Pair(0.10, 0.50)
        val cost = inputTokens / 1_000_000.0 * price.first +
            outputTokens / 1_000_000.0 * price.second +
            searches * 0.01

        return ResultParser.parse(answer.toString(), citations, cost, searches)
    }

    private fun userText(texts: List<String>, imageCount: Int): String {
        val sb = StringBuilder()
        if (imageCount > 0) {
            sb.append("Attached are $imageCount screenshot image(s) of a chat conversation, in order from top to bottom ")
            sb.append("(a long screenshot may be split into several images that overlap slightly). ")
            sb.append("Read the messages in them. In chat apps the phone owner's own messages are usually on the right.\n\n")
        }
        if (texts.isNotEmpty()) {
            sb.append("Messages to check, in the order they appeared:\n")
            texts.forEachIndexed { i, t ->
                sb.append(i + 1).append(". \"\"\"").append(t).append("\"\"\"\n")
            }
        }
        sb.append("\nFact-check the check-worthy factual claims in these messages.")
        return sb.toString()
    }

    private fun systemPrompt(ctx: Context): String {
        val today = SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH).format(Date())
        val language = when (Prefs.language(ctx)) {
            Prefs.LANG_EN -> "English"
            Prefs.LANG_PT -> "European Portuguese"
            else -> "the same language as the messages"
        }
        return """
            You are a careful, neutral fact-checker. Today's date is $today.
            The user is reading a private chat conversation and wants to know whether the factual claims in some messages are accurate.

            1. Find the check-worthy factual claims in the messages: statements about the world that can be verified (numbers, events, quotes, scientific or health claims, laws, prices, who did what). Ignore greetings, jokes, opinions and personal plans, unless they rest on a factual claim. Merge duplicates. At most 6 claims, most important first.
            2. Verify each claim with web search. Prefer primary and official sources, reputable news outlets and established fact-checkers (for example Polígrafo, Observador Fact Check, Maldita, AFP Fact Check, Reuters Fact Check, Full Fact, EUvsDisinfo). Prefer recent sources for anything that can change. Keep the number of searches small.
            3. Give each claim one verdict: "true", "mostly_true", "misleading", "false", "unverifiable" (not enough reliable evidence either way) or "opinion". Be honest about uncertainty. Only cite URLs that appeared in your search results; never invent a source.

            Write the summary and explanations in $language. Each explanation: 1 to 3 short sentences saying what is actually true.

            End your answer with exactly one block in this format, containing valid JSON (no comments, no trailing commas):
            <result>{"summary": "one sentence overall verdict", "items": [{"claim": "the claim, briefly", "verdict": "false", "explanation": "...", "sources": [{"title": "...", "url": "https://..."}]}]}</result>
            If there is nothing check-worthy, return an empty "items" array and say so in "summary".
        """.trimIndent()
    }

    private fun post(key: String, body: JSONObject): JSONObject {
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20_000
            conn.readTimeout = 150_000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2023-06-01")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val apiMessage = try {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                } catch (e: Exception) {
                    null
                }
                throw FactCheckException(
                    when (code) {
                        401 -> "The API key was rejected. Check it in the Fact Check app."
                        429 -> "Too many requests right now. Wait a moment and try again."
                        529 -> "The API is overloaded right now. Try again in a minute."
                        else -> "API error $code: ${apiMessage ?: raw.take(200)}"
                    }
                )
            }
            return JSONObject(raw)
        } finally {
            conn.disconnect()
        }
    }
}
