package com.lixmodz.swipemacro

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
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
    private var loopEnabled = false
    private var floatingView: TextView? = null
    private var floatingParams: WindowManager.LayoutParams? = null
    private var windowManager: WindowManager? = null

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { stopPlayback() }
    override fun onDestroy() {
        stopPlayback()
        if (instance === this) instance = null
        try { floatingView?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        floatingView = null
        super.onDestroy()
    }

    fun playMacro(json: String, speed: Float, loop: Boolean = false) {
        stopPlayback()
        loopEnabled = loop
        val strokes = try { JSONArray(json) } catch (_: Exception) { return }
        if (strokes.length() == 0) return
        playing = true
        floatingView?.text = "Ⅱ"
        playStroke(strokes, 0, speed.coerceIn(0.25f, 3f))
    }

    private fun playStroke(strokes: JSONArray, index: Int, speed: Float) {
        if (!playing) return
        if (index >= strokes.length()) {
            if (loopEnabled) { playStroke(strokes, 0, speed); return }
            playing = false
            floatingView?.text = "▶"
            return
        }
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
        floatingView?.text = "▶"
    }

    fun applyFloatingSettings(sizeDp: Int, alphaPercent: Int) {
        val view = floatingView ?: return
        val size = sizeDp.coerceIn(40, 110)
        view.alpha = alphaPercent.coerceIn(15, 100) / 100f
        floatingParams?.let { params ->
            params.width = (size * resources.displayMetrics.density).toInt()
            params.height = params.width
            try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
        }
    }

    fun toggleFloatingButton() {
        if (floatingView != null) {
            try { windowManager?.removeView(floatingView) } catch (_: Exception) {}
            floatingView = null
            floatingParams = null
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val bubble = TextView(this).apply {
            text = "▶"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(255, 205, 35))
                setStroke(2, Color.WHITE)
            }
            setOnClickListener { if (playing) { stopPlayback(); text = "▶" } else { playSelectedFromStorage(); text = "Ⅱ" } }
            setOnLongClickListener { stopPlayback(); text = "▶"; true }
        }
        val params = WindowManager.LayoutParams(
            58, 58,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 30; y = 220 }
        bubble.setOnTouchListener(object : android.view.View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var startX = 0
            private var startY = 0
            private var moved = false
            override fun onTouch(v: android.view.View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY
                        startX = params.x; startY = params.y; moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).toInt()
                        val dy = (event.rawY - downY).toInt()
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                        if (moved) {
                            params.x = startX + dx; params.y = startY + dy
                            try { windowManager?.updateViewLayout(bubble, params) } catch (_: Exception) {}
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) bubble.performClick()
                        return true
                    }
                }
                return true
            }
        })
        try {
            windowManager?.addView(bubble, params)
            floatingView = bubble
            floatingParams = params
            val prefs = getSharedPreferences("macros", MODE_PRIVATE)
            applyFloatingSettings(prefs.getInt("bubble_size", 58), prefs.getInt("bubble_alpha", 85))
        } catch (_: Exception) {
            floatingView = null
            floatingParams = null
        }
    }

    private fun playSelectedFromStorage() {
        val prefs = getSharedPreferences("macros", MODE_PRIVATE)
        val raw = prefs.getString("items", "[]") ?: "[]"
        val items = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        if (items.length() == 0) return
        val index = prefs.getInt("selected", 0).coerceIn(0, items.length() - 1)
        val macro = items.optJSONObject(index)?.optString("data") ?: return
        val speed = prefs.getFloat("speed", 1f)
        val loop = prefs.getBoolean("loop", false)
        playMacro(macro, speed, loop)
    }

    companion object {
        @Volatile var instance: MacroAccessibilityService? = null
            private set
    }
}
