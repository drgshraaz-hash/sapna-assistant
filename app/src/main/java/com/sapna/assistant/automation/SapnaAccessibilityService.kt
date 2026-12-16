package com.sapna.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The permitted UI-automation engine. Android only allows an app to tap, type
 * and scroll on the user's behalf through an Accessibility Service, so all
 * hands-free control flows through here.
 *
 * It only acts on explicit user voice commands — it never records audio and
 * never touches passwords or OTP fields (see [isSensitiveField]).
 */
class SapnaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // We act on demand from voice commands, so events are not needed.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // -------------------------------------------------------------- helpers

    fun root(): AccessibilityNodeInfo? = try { rootInActiveWindow } catch (t: Throwable) { null }

    fun currentPackage(): String? = root()?.packageName?.toString()

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun notifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun lockScreen(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false

    /** Depth-first collection of all nodes in the current window. */
    fun allNodes(): List<AccessibilityNodeInfo> {
        val root = root() ?: return emptyList()
        val out = ArrayList<AccessibilityNodeInfo>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var guard = 0
        while (stack.isNotEmpty() && guard < 5000) {
            guard++
            val node = stack.removeLast()
            out.add(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return out
    }

    fun findByText(text: String, exact: Boolean = false): AccessibilityNodeInfo? {
        val q = text.lowercase().trim()
        val nodes = allNodes()
        return nodes.firstOrNull { matchesText(it, q, exact) && (it.isClickable || it.parent != null) }
            ?: nodes.firstOrNull { matchesText(it, q, exact) }
    }

    fun findAllByText(text: String): List<AccessibilityNodeInfo> {
        val q = text.lowercase().trim()
        return allNodes().filter { matchesText(it, q, false) }
    }

    private fun matchesText(node: AccessibilityNodeInfo, q: String, exact: Boolean): Boolean {
        val t = node.text?.toString()?.lowercase()
        val d = node.contentDescription?.toString()?.lowercase()
        val v = node.viewIdResourceName?.substringAfterLast('/')?.lowercase()
        fun hit(s: String?) = s != null && if (exact) s == q else s.contains(q)
        return hit(t) || hit(d) || hit(v)
    }

    fun findByViewIdShort(idShort: String): AccessibilityNodeInfo? =
        allNodes().firstOrNull {
            it.viewIdResourceName?.substringAfterLast('/')?.equals(idShort, ignoreCase = true) == true
        }

    /** Clicks a node, walking up to the nearest clickable ancestor if needed. */
    fun clickNode(node: AccessibilityNodeInfo?): Boolean {
        var n = node ?: return false
        if (isSensitiveField(n)) return false
        var hops = 0
        while (n != null && hops < 6) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
            hops++
        }
        // last resort: tap the centre of the node
        return node.let { tapCenter(it) }
    }

    fun clickByText(text: String): Boolean = clickNode(findByText(text))

    fun clickByViewIdShort(idShort: String): Boolean = clickNode(findByViewIdShort(idShort))

    fun tapCenter(node: AccessibilityNodeInfo): Boolean {
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return tap(rect.centerX().toFloat(), rect.centerY().toFloat())
    }

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Sets text on the currently focused editable field (or finds one). */
    fun typeText(text: String): Boolean {
        val root = root() ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = when {
            focused != null && focused.isEditable && !isSensitiveField(focused) -> focused
            else -> allNodes().firstOrNull { it.isEditable && it.isVisibleToUser && !isSensitiveField(it) }
        } ?: return false
        return setNodeText(target, text)
    }

    fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        if (isSensitiveField(node)) return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Replaces text in the node matched by [hintOrId]. */
    fun typeInto(text: String, hintOrId: String): Boolean {
        val node = findByViewIdShort(hintOrId) ?: findByText(hintOrId) ?: return typeText(text)
        return setNodeText(node, text)
    }

    fun scrollForward(): Boolean {
        val scroller = allNodes().firstOrNull { it.isScrollable }
        if (scroller != null && scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
        return swipe(0.5f, 0.75f, 0.5f, 0.3f)
    }

    fun scrollBackward(): Boolean {
        val scroller = allNodes().firstOrNull { it.isScrollable }
        if (scroller != null && scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
        return swipe(0.5f, 0.3f, 0.5f, 0.75f)
    }

    /** Swipe using fractional screen coordinates. */
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 300): Boolean {
        val dm = resources.displayMetrics
        val path = Path().apply {
            moveTo(x1 * dm.widthPixels, y1 * dm.heightPixels)
            lineTo(x2 * dm.widthPixels, y2 * dm.heightPixels)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** All visible text on screen, used for reading WhatsApp chats aloud. */
    fun screenText(): String {
        val sb = StringBuilder()
        allNodes().forEach { n ->
            val t = n.text?.toString()
            if (!t.isNullOrBlank() && sb.lastIndexOf(t) != sb.length - t.length) {
                sb.append(t).append("\n")
            }
        }
        return sb.toString().trim()
    }

    /**
     * Detects password / OTP / PIN fields so SAPNA never types into or reads
     * them. This is a hard safety rule, not configurable.
     */
    fun isSensitiveField(node: AccessibilityNodeInfo?): Boolean {
        val n = node ?: return false
        val id = n.viewIdResourceName?.lowercase() ?: ""
        val hint = (n.hintText?.toString() ?: "").lowercase()
        val desc = (n.contentDescription?.toString() ?: "").lowercase()
        val sensitive = listOf("password", "passwd", "pwd", "otp", "pin", "cvv", "card", "upi", "passcode")
        if (n.isPassword) return true
        return sensitive.any { id.contains(it) || hint.contains(it) || desc.contains(it) }
    }

    companion object {
        private const val TAG = "SapnaA11y"

        @Volatile
        var instance: SapnaAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
