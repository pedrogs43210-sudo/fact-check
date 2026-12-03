package com.factcheck.overlay

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.text.TextUtils
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Builds the result cards; shared by the overlay and the basket screen. */
object ResultRenderer {

    fun verdictStyle(v: String): Pair<String, Int> = when (v.replace(' ', '_')) {
        "true" -> "True" to 0xFF1E8E3E.toInt()
        "mostly_true" -> "Mostly true" to 0xFF4E8F2B.toInt()
        "misleading" -> "Misleading" to 0xFFE37400.toInt()
        "false" -> "False" to 0xFFD93025.toInt()
        "opinion" -> "Opinion" to 0xFF6B5CA5.toInt()
        else -> "Unverified" to 0xFF5F6368.toInt()
    }

    fun render(ctx: Context, r: CheckResult, into: LinearLayout, openUrl: (String) -> Unit) {
        val d = { v: Int -> Ui.dp(ctx, v) }

        if (r.summary.isNotBlank()) {
            into.addView(Ui.text(ctx, r.summary, 15f, Ui.INK, bold = true), Ui.lp(Ui.MATCH, Ui.WRAP))
        }

        for (item in r.items) {
            val card = Ui.vertical(ctx).apply {
                background = Ui.rounded(Ui.CARD, d(14).toFloat(), Ui.LINE, d(1))
                setPadding(d(14), d(12), d(14), d(12))
            }
            val (label, color) = verdictStyle(item.verdict)
            val badge = Ui.text(ctx, label.uppercase(Locale.ROOT), 12f, Color.WHITE, bold = true).apply {
                background = Ui.rounded(color, d(10).toFloat())
                setPadding(d(9), d(3), d(9), d(3))
            }
            card.addView(badge, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
            if (item.claim.isNotBlank()) {
                card.addView(Ui.text(ctx, "“${item.claim}”", 14f, Ui.INK, bold = true), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(8)))
            }
            if (item.explanation.isNotBlank()) {
                card.addView(Ui.text(ctx, item.explanation, 14f, Ui.INK), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(6)))
            }
            for (s in item.sources.take(4)) {
                card.addView(link(ctx, s, openUrl), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(6)))
            }
            into.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP, top = d(10)))
        }

        if (r.rawText != null) {
            into.addView(Ui.text(ctx, r.rawText, 14f, Ui.INK), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(10)))
        }

        if (r.extraSources.isNotEmpty()) {
            into.addView(Ui.text(ctx, "Sources", 13f, Ui.MUTED, bold = true), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(12)))
            for (s in r.extraSources) into.addView(link(ctx, s, openUrl), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(4)))
        }

        into.addView(Ui.text(ctx, footer(r), 12f, Ui.MUTED), Ui.lp(Ui.MATCH, Ui.WRAP, top = d(14)))
    }

    private fun footer(r: CheckResult): String {
        val parts = mutableListOf<String>()
        if (r.costUsd != null) parts.add("≈ $" + String.format(Locale.US, "%.3f", r.costUsd))
        parts.add(if (r.searches == 1) "1 search" else "${r.searches} searches")
        parts.add("AI can be wrong: open the sources before you reply.")
        return parts.joinToString(" · ")
    }

    private fun link(ctx: Context, s: Source, openUrl: (String) -> Unit): TextView {
        val host = try {
            Uri.parse(s.url).host?.removePrefix("www.") ?: ""
        } catch (e: Exception) {
            ""
        }
        val label = if (host.isNotEmpty() && !s.title.contains(host)) "${s.title} — $host" else s.title
        return Ui.text(ctx, "↗ $label", 13f, Ui.ACCENT).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { openUrl(s.url) }
        }
    }

    fun asPlainText(r: CheckResult): String {
        val sb = StringBuilder()
        if (r.summary.isNotBlank()) sb.append(r.summary).append("\n\n")
        for (item in r.items) {
            sb.append(verdictStyle(item.verdict).first.uppercase(Locale.ROOT)).append(": ").append(item.claim).append('\n')
            if (item.explanation.isNotBlank()) sb.append(item.explanation).append('\n')
            for (s in item.sources.take(4)) sb.append(s.url).append('\n')
            sb.append('\n')
        }
        if (r.rawText != null) sb.append(r.rawText).append("\n\n")
        for (s in r.extraSources) sb.append(s.url).append('\n')
        return sb.toString().trim()
    }
}
