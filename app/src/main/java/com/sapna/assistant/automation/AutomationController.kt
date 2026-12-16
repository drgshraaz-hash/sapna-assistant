package com.sapna.assistant.automation

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * High-level, coroutine-friendly helpers on top of [SapnaAccessibilityService].
 * UI automation is timing-sensitive, so everything polls for the target node
 * until it appears or a timeout elapses. Gestures are dispatched on the main
 * thread as required by the platform.
 */
object AutomationController {

    private val main = Handler(Looper.getMainLooper())

    fun isReady(): Boolean = SapnaAccessibilityService.isRunning()

    fun service(): SapnaAccessibilityService? = SapnaAccessibilityService.instance

    suspend fun waitForNode(
        timeoutMs: Long = 6000,
        pollMs: Long = 150,
        finder: (SapnaAccessibilityService) -> AccessibilityNodeInfo?
    ): AccessibilityNodeInfo? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val svc = service()
            if (svc != null) {
                finder(svc)?.let { return it }
            }
            delay(pollMs)
        }
        return null
    }

    suspend fun waitAndClickByText(text: String, timeoutMs: Long = 6000): Boolean {
        val node = waitForNode(timeoutMs) { it.findByText(text) } ?: return false
        return clickNode(node)
    }

    suspend fun waitAndClickByIdShort(idShort: String, timeoutMs: Long = 6000): Boolean {
        val node = waitForNode(timeoutMs) { it.findByViewIdShort(idShort) } ?: return false
        return clickNode(node)
    }

    suspend fun waitAndType(text: String, hintOrId: String, timeoutMs: Long = 6000): Boolean {
        val node = waitForNode(timeoutMs) { svc ->
            svc.findByViewIdShort(hintOrId) ?: svc.findByText(hintOrId)
        } ?: return false
        return mainPost { service()?.setNodeText(node, text) } ?: false
    }

    fun clickNode(node: AccessibilityNodeInfo): Boolean =
        mainPost { service()?.clickNode(node) } ?: false

    fun tap(x: Float, y: Float): Boolean = mainPost { service()?.tap(x, y) } ?: false

    fun longPress(x: Float, y: Float, durationMs: Long = 900): Boolean = mainPost {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        service()?.dispatchGesture(gesture, null, null)
    } ?: false

    /** Runs [block] on the main thread and returns its result (null on timeout). */
    private fun <T> mainPost(block: () -> T): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val ref = AtomicReference<T>()
        val latch = CountDownLatch(1)
        main.post {
            try { ref.set(block()) } catch (_: Throwable) {} finally { latch.countDown() }
        }
        return if (latch.await(3, TimeUnit.SECONDS)) ref.get() else null
    }
}
