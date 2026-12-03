package com.factcheck.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

/** Reads chat messages from the accessibility tree of the app in front. */
object ScreenReader {
    private const val MAX_DEPTH = 60
    private const val MAX_NODES = 4000

    /** Labels of buttons and other chrome that are never messages (compared in lower case). */
    private val UI_LABELS = setOf(
        "type a message", "aa", "message", "send", "like", "voice clip", "gallery", "camera",
        "more actions", "open more actions", "choose a gif or sticker", "back", "navigate up",
        "audio call", "video call", "start a voice call", "start a video call", "conversation information",
        "info", "active now", "seen", "delivered", "sent", "sending", "emoji", "attach", "reply", "forward",
        "copy", "more", "remove", "react", "search"
    )

    private data class Found(val text: String, val top: Int)

    fun findTargetRoot(service: AccessibilityService, targets: Set<String>): AccessibilityNodeInfo? {
        val windows = try {
            service.windows
        } catch (e: Exception) {
            emptyList<AccessibilityWindowInfo>()
        }
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = w.root ?: continue
            if (targets.contains(root.packageName?.toString() ?: "")) return root
        }
        val active = service.rootInActiveWindow
        if (active != null && targets.contains(active.packageName?.toString() ?: "")) return active
        return null
    }

    /** Visible messages, top to bottom. */
    fun collectMessages(root: AccessibilityNodeInfo): List<String> {
        val found = mutableListOf<Found>()
        walk(root) { node, _ ->
            if (!node.isVisibleToUser || node.isEditable) return@walk
            val t = bestText(node) ?: return@walk
            if (!looksLikeMessage(t)) return@walk
            val r = Rect()
            node.getBoundsInScreen(r)
            found.add(Found(t, r.top))
        }

        val unique = LinkedHashMap<String, Int>()
        for (f in found) if (!unique.containsKey(f.text)) unique[f.text] = f.top
        var list = unique.entries.map { Found(it.key, it.value) }

        // Drop containers whose description repeats two or more separate messages.
        val all = list
        list = list.filter { outer ->
            all.count { it !== outer && it.text.length < outer.text.length && outer.text.contains(it.text) } < 2
        }
        // Where "text" also appears as "Name, text, 12:30", keep only the fuller version.
        val kept = list
        list = list.filter { inner ->
            kept.none {
                it !== inner && it.text.length > inner.text.length &&
                    it.text.length <= inner.text.length + 150 && it.text.contains(inner.text)
            }
        }
        return list.sortedBy { it.top }.map { it.text }
    }

    /** All readable text inside one node (used for the long-pressed message). */
    fun textOf(node: AccessibilityNodeInfo): String {
        val parts = LinkedHashSet<String>()
        walk(node) { n, _ ->
            val t = bestText(n) ?: return@walk
            if (!isUiLabel(t)) parts.add(t)
        }
        // Drop parts already contained in a longer part.
        val list = parts.toList()
        val filtered = list.filter { p -> list.none { it !== p && it.length > p.length && it.contains(p) } }
        return filtered.joinToString("\n").take(2000)
    }

    /** Raw dump of what the app exposes, for debug mode. */
    fun debugDump(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        var lines = 0
        walk(root) { n, depth ->
            if (lines >= 400) return@walk
            val text = n.text?.toString()?.replace("\n", " ")
            val desc = n.contentDescription?.toString()?.replace("\n", " ")
            val id = n.viewIdResourceName
            if (text.isNullOrBlank() && desc.isNullOrBlank() && id == null) return@walk
            val r = Rect()
            n.getBoundsInScreen(r)
            sb.append("  ".repeat(minOf(depth, 12)))
            sb.append(n.className?.toString()?.substringAfterLast('.') ?: "?")
            if (!text.isNullOrBlank()) sb.append(" | t=").append(text.take(160))
            if (!desc.isNullOrBlank()) sb.append(" | d=").append(desc.take(160))
            if (id != null) sb.append(" | id=").append(id.substringAfter(":id/"))
            sb.append(" | y=").append(r.top)
            if (!n.isVisibleToUser) sb.append(" | hidden")
            sb.append('\n')
            lines++
        }
        if (lines == 0) sb.append("(no readable nodes found)\n")
        return sb.toString()
    }

    private fun bestText(node: AccessibilityNodeInfo): String? {
        val t = node.text?.toString()?.trim().orEmpty()
        val d = node.contentDescription?.toString()?.trim().orEmpty()
        val best = if (d.length > t.length) d else t
        return best.ifBlank { null }
    }

    private fun isUiLabel(t: String): Boolean = UI_LABELS.contains(t.lowercase(Locale.ROOT))

    private fun looksLikeMessage(t: String): Boolean {
        if (t.length < 12 || t.length > 2500) return false
        if (!t.contains(' ')) return false
        if (isUiLabel(t)) return false
        return true
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo, Int) -> Unit) {
        var count = 0
        fun go(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || count >= MAX_NODES) return
            count++
            visit(node, depth)
            for (i in 0 until node.childCount) {
                val child = try {
                    node.getChild(i)
                } catch (e: Exception) {
                    null
                } ?: continue
                go(child, depth + 1)
            }
        }
        go(root, 0)
    }
}
