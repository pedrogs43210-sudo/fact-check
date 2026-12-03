package com.factcheck.overlay

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class Source(val title: String, val url: String)

data class CheckItem(
    val claim: String,
    val verdict: String,
    val explanation: String,
    val sources: List<Source>
)

data class CheckResult(
    val summary: String,
    val items: List<CheckItem>,
    /** Set only when the model's answer could not be parsed: the answer is then shown as plain text. */
    val rawText: String?,
    val costUsd: Double?,
    val searches: Int,
    /** Sources cited in the answer, shown when the items themselves carry none. */
    val extraSources: List<Source>
)

class FactCheckException(message: String) : Exception(message)

object ResultParser {
    fun parse(text: String, citations: Map<String, String>, cost: Double?, searches: Int): CheckResult {
        val fallbackSources = citations.entries.take(6).map { Source(it.value.ifBlank { it.key }, it.key) }
        val start = text.lastIndexOf("<result>")
        val end = text.lastIndexOf("</result>")
        if (start >= 0 && end > start) {
            val obj = tryJson(text.substring(start + "<result>".length, end))
            if (obj != null) {
                val items = mutableListOf<CheckItem>()
                val arr = obj.optJSONArray("items") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sources = mutableListOf<Source>()
                    val sa = o.optJSONArray("sources")
                    if (sa != null) {
                        for (j in 0 until sa.length()) {
                            val s = sa.optJSONObject(j) ?: continue
                            val url = s.optString("url")
                            if (url.startsWith("http")) sources.add(Source(s.optString("title").ifBlank { url }, url))
                        }
                    }
                    items.add(
                        CheckItem(
                            claim = o.optString("claim"),
                            verdict = o.optString("verdict").lowercase(Locale.ROOT).trim(),
                            explanation = o.optString("explanation"),
                            sources = sources
                        )
                    )
                }
                val itemsHaveSources = items.any { it.sources.isNotEmpty() }
                return CheckResult(
                    summary = obj.optString("summary"),
                    items = items,
                    rawText = null,
                    costUsd = cost,
                    searches = searches,
                    extraSources = if (itemsHaveSources) emptyList() else fallbackSources
                )
            }
        }
        val cleaned = text.replace(Regex("</?result>"), "").trim()
        return CheckResult(
            summary = "",
            items = emptyList(),
            rawText = cleaned.ifBlank { "No answer came back. Try again." },
            costUsd = cost,
            searches = searches,
            extraSources = fallbackSources
        )
    }

    private fun tryJson(s: String): JSONObject? {
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try {
            JSONObject(s.substring(a, b + 1))
        } catch (e: Exception) {
            null
        }
    }
}
