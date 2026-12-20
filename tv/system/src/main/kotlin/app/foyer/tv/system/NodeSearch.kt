package app.foyer.tv.system

import android.graphics.Rect
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import app.foyer.protocol.model.RemoteKey
import kotlin.math.abs

/** Focus navigation helpers on top of the accessibility node tree. */
internal object NodeSearch {
    private const val MAX_NODES = 3000

    fun direction(key: RemoteKey): Int? = when (key) {
        RemoteKey.DPAD_UP -> View.FOCUS_UP
        RemoteKey.DPAD_DOWN -> View.FOCUS_DOWN
        RemoteKey.DPAD_LEFT -> View.FOCUS_LEFT
        RemoteKey.DPAD_RIGHT -> View.FOCUS_RIGHT
        else -> null
    }

    /** Current focus: input focus first, then accessibility focus. */
    fun currentFocus(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)

    fun collectFocusable(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        var seen = 0
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || seen++ > MAX_NODES) return
            if (n.isVisibleToUser) {
                if (n.isFocusable && n.isEnabled) out += n
                for (i in 0 until n.childCount) walk(n.getChild(i))
            }
        }
        walk(root)
        return out
    }

    /** Picks the nearest focusable node in [direction] from [from]. Used when the framework search finds nothing. */
    fun geometric(root: AccessibilityNodeInfo, from: AccessibilityNodeInfo, direction: Int): AccessibilityNodeInfo? {
        val cur = Rect().also { from.getBoundsInScreen(it) }
        var best: AccessibilityNodeInfo? = null
        var bestScore = Long.MAX_VALUE
        val r = Rect()
        for (c in collectFocusable(root)) {
            if (c == from) continue
            c.getBoundsInScreen(r)
            if (r.isEmpty) continue
            val major: Int
            val minor: Int
            when (direction) {
                View.FOCUS_UP -> { if (r.centerY() >= cur.centerY()) continue; major = cur.centerY() - r.centerY(); minor = abs(cur.centerX() - r.centerX()) }
                View.FOCUS_DOWN -> { if (r.centerY() <= cur.centerY()) continue; major = r.centerY() - cur.centerY(); minor = abs(cur.centerX() - r.centerX()) }
                View.FOCUS_LEFT -> { if (r.centerX() >= cur.centerX()) continue; major = cur.centerX() - r.centerX(); minor = abs(cur.centerY() - r.centerY()) }
                else -> { if (r.centerX() <= cur.centerX()) continue; major = r.centerX() - cur.centerX(); minor = abs(cur.centerY() - r.centerY()) }
            }
            val score = major.toLong() * major + 4L * minor * minor
            if (score < bestScore) { bestScore = score; best = AccessibilityNodeInfo.obtain(c) }
        }
        return best
    }

    /** Walks up to the nearest clickable ancestor (or the node itself). */
    fun clickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth++ < 8) {
            if (n.isClickable) return n
            n = n.parent
        }
        return null
    }
}
