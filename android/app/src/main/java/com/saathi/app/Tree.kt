package com.saathi.app

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** Turns the accessibility tree into a compact, LLM-friendly text listing with numeric ids. */
class Snapshot(val pkg: String, val text: String, val nodes: Map<Int, AccessibilityNodeInfo>)

object Tree {
    private const val MAX_LINES = 320

    fun snapshot(root: AccessibilityNodeInfo?, screenW: Int, screenH: Int): Snapshot {
        if (root == null) return Snapshot("?", "(screen not readable)", emptyMap())
        val sb = StringBuilder()
        val map = HashMap<Int, AccessibilityNodeInfo>()
        var next = 1
        var lines = 0
        val r = Rect()

        fun clip(s: CharSequence?, n: Int = 80): String? {
            val t = s?.toString()?.replace(Regex("\\s+"), " ")?.trim() ?: return null
            if (t.isEmpty()) return null
            return if (t.length > n) t.substring(0, n) + "…" else t
        }

        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (lines >= MAX_LINES) return
            n.getBoundsInScreen(r)
            val onScreen = r.width() > 0 && r.height() > 0 && r.right > 0 && r.bottom > 0 && r.left < screenW && r.top < screenH
            if (!n.isVisibleToUser && !onScreen) return
            val text = clip(n.text)
            val desc = clip(n.contentDescription)
            val hint = clip(n.hintText)
            val clickable = n.isClickable || n.isLongClickable
            val useful = text != null || desc != null || hint != null || clickable || n.isEditable ||
                n.isScrollable || n.isCheckable
            var childDepth = depth
            if (useful && onScreen) {
                val id = next++
                map[id] = n
                val cls = n.className?.toString()?.substringAfterLast('.') ?: "View"
                sb.append("  ".repeat(depth.coerceAtMost(8))).append('[').append(id).append("] ").append(cls)
                if (text != null) sb.append(" \"").append(text).append('"')
                val extra = listOfNotNull(desc?.takeIf { it != text }, hint?.takeIf { it != text && it != desc })
                if (extra.isNotEmpty()) sb.append(" {").append(extra.joinToString(" | ")).append('}')
                sb.append(" @(").append(r.centerX()).append(',').append(r.centerY()).append(')')
                if (clickable) sb.append(" click")
                if (n.isEditable) sb.append(" edit")
                if (n.isScrollable) sb.append(" scroll")
                if (n.isCheckable) sb.append(if (n.isChecked) " checked" else " check")
                if (n.isPassword) sb.append(" pwd")
                if (n.isFocused) sb.append(" focus")
                sb.append('\n')
                lines++
                childDepth = depth + 1
            }
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                walk(c, childDepth)
            }
        }
        walk(root, 0)
        if (lines >= MAX_LINES) sb.append("… (truncated)\n")
        return Snapshot(root.packageName?.toString() ?: "?", sb.toString(), map)
    }
}
