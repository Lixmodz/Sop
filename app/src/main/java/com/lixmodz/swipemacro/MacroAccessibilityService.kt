package com.lixmodz.swipemacro

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.GestureDescription
import org.json.JSONArray
import org.json.JSONObject

class MacroAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var playing = false

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { stopPlayback() }
    override fun onDestroy() {
        stopPlayback()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun playMacro(json: String, speed: Float) {
        stopPlayback()
        val strokes = try { JSONArray(json) } catch (_: Exception) { return }
        if (strokes.length() == 0) return
        playing = true
        playStroke(strokes, 0, speed.coerceIn(0.25f, 3f))
    }

    private fun playStroke(strokes: JSONArray, index: Int, speed: Float) {
        if (!playing || index >= strokes.length()) { playing = false; return }
        val item = strokes.optJSONObject(index) ?: run { playStroke(strokes, index + 1, speed); return }
        val points = item.optJSONArray("points") ?: run { playStroke(strokes, index + 1, speed); return }
        if (points.length() == 0) { playStroke(strokes, index + 1, speed); return }
        val path = Path()
        val first = points.optJSONObject(0) ?: return
        path.moveTo(first.optDouble("x").toFloat(), first.optDouble("y").toFloat())
        for (i in 1 until points.length()) {
            val p = points.optJSONObject(i) ?: continue
            path.lineTo(p.optDouble("x").toFloat(), p.optDouble("y").toFloat())
        }
        if (points.length() == 1) path.lineTo(first.optDouble("x").toFloat() + 1f, first.optDouble("y").toFloat())
        val firstTime = first.optLong("t")
        val lastTime = points.optJSONObject(points.length() - 1)?.optLong("t") ?: firstTime + 180
        val duration = ((lastTime - firstTime).coerceAtLeast(100) / speed).toLong().coerceIn(60, 6000)
        val gap = (item.optLong("gap", 0) / speed).toLong().coerceAtLeast(0)
        handler.postDelayed({
            if (!playing) return@postDelayed
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
                .build()
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    playStroke(strokes, index + 1, speed)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    stopPlayback()
                }
            }, null)
        }, gap)
    }

    fun stopPlayback() {
        playing = false
        handler.removeCallbacksAndMessages(null)
        try { cancelGesture() } catch (_: Exception) {}
    }

    companion object {
        @Volatile var instance: MacroAccessibilityService? = null
            private set
    }
}
