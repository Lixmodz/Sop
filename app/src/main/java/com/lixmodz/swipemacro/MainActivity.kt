package com.lixmodz.swipemacro

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("macros", Context.MODE_PRIVATE) }
    private val macros = mutableListOf<Pair<String, String>>()
    private var recording = false
    private var selected = -1
    private var speed = 1f
    private lateinit var status: TextView
    private lateinit var macroList: LinearLayout
    private lateinit var pad: GesturePad
    private lateinit var recordButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(18, 18, 18)
        window.navigationBarColor = Color.rgb(18, 18, 18)
        buildScreen()
        loadMacros()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 18)
            setBackgroundColor(Color.rgb(18, 18, 18))
        }
        fun text(value: String, size: Float = 16f, color: Int = Color.WHITE) =
            TextView(this).apply { this.text = value; textSize = size; setTextColor(color); setPadding(4, 8, 4, 8) }
        root.addView(text("SWIPE MACRO", 25f, Color.rgb(255, 205, 35)))
        root.addView(text("Graba gestos en el área de prueba y guárdalos con un nombre.", 14f, Color.LTGRAY))
        status = text("Listo · Accesibilidad desactivada", 14f, Color.rgb(255, 205, 35))
        root.addView(status)
        pad = GesturePad(this)
        root.addView(pad, LinearLayout.LayoutParams(-1, 220).apply { topMargin = 8; bottomMargin = 8 })

        recordButton = Button(this).apply {
            text = "GRABAR MACRO"
            setOnClickListener {
                recording = !recording
                if (recording) {
                    pad.clearRecording()
                    pad.setRecording(true)
                    status.text = "● GRABANDO… realiza los gestos dentro del área"
                    recordButton.text = "PARAR MACRO"
                } else {
                    pad.setRecording(false)
                    status.text = "Grabación detenida · ${pad.recordedCount()} gesto(s)"
                    recordButton.text = "GRABAR MACRO"
                    if (pad.recordedCount() > 0) askSave()
                }
            }
        }
        root.addView(recordButton)
        root.addView(Button(this).apply {
            text = "CANCELAR GRABACIÓN"
            setOnClickListener {
                recording = false
                pad.setRecording(false)
                pad.clearRecording()
                recordButton.text = "GRABAR MACRO"
                status.text = "Grabación descartada"
            }
        })
        root.addView(text("Velocidad de reproducción", 15f))
        val speedLabel = text("1.00x", 14f, Color.rgb(255, 205, 35))
        root.addView(speedLabel)
        root.addView(SeekBar(this).apply {
            max = 275
            progress = 75
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    speed = (25 + progress).toFloat() / 100f
                    prefs.edit().putFloat("speed", speed).apply()
                    speedLabel.text = String.format(java.util.Locale.US, "%.2fx", speed)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
        val loopCheck = CheckBox(this).apply {
            text = "BUCLE · repetir hasta detener desde el botón flotante"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("loop", false)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("loop", checked).apply() }
        }
        root.addView(loopCheck)
        root.addView(text("Tamaño del botón flotante", 15f))
        val sizeLabel = text("58 dp", 13f, Color.rgb(255, 205, 35))
        root.addView(sizeLabel)
        root.addView(SeekBar(this).apply {
            max = 70
            progress = prefs.getInt("bubble_size", 58) - 40
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 40
                    prefs.edit().putInt("bubble_size", value).apply()
                    sizeLabel.text = "$value dp"
                    MacroAccessibilityService.instance?.applyFloatingSettings(value, prefs.getInt("bubble_alpha", 85))
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
        root.addView(text("Transparencia del botón flotante", 15f))
        val alphaLabel = text("85%", 13f, Color.rgb(255, 205, 35))
        root.addView(alphaLabel)
        root.addView(SeekBar(this).apply {
            max = 85
            progress = prefs.getInt("bubble_alpha", 85) - 15
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 15
                    prefs.edit().putInt("bubble_alpha", value).apply()
                    alphaLabel.text = "$value%"
                    MacroAccessibilityService.instance?.applyFloatingSettings(prefs.getInt("bubble_size", 58), value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        })
        root.addView(text("MIS MACROS", 18f, Color.rgb(255, 205, 35)))
        macroList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(macroList)
        root.addView(Button(this).apply {
            text = "REPRODUCIR SELECCIONADA"
            setOnClickListener { playSelected() }
        })
        root.addView(Button(this).apply {
            text = "DETENER REPRODUCCIÓN"
            setOnClickListener {
                MacroAccessibilityService.instance?.stopPlayback()
                status.text = "Reproducción detenida"
            }
        })
        root.addView(Button(this).apply {
            text = "ACTIVAR ACCESIBILIDAD"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "BOTÓN FLOTANTE · MOSTRAR / OCULTAR"
            setOnClickListener {
                val service = MacroAccessibilityService.instance
                if (service == null) {
                    Toast.makeText(this@MainActivity, "Primero activa Swipe Macro en Accesibilidad", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } else {
                    service.toggleFloatingButton()
                    Toast.makeText(this@MainActivity, "Botón flotante cambiado", Toast.LENGTH_SHORT).show()
                }
            }
        })
        root.addView(text("Nota: Android requiere activar manualmente el servicio. Android no permite capturar los toques de otras apps como Free Fire desde una app normal. Esta versión graba en el área de prueba y reproduce con Accesibilidad.", 12f, Color.LTGRAY))
        setContentView(android.widget.ScrollView(this).apply { addView(root) })
    }

    private fun askSave() {
        val input = EditText(this).apply { hint = "Nombre de la macro" }
        AlertDialog.Builder(this).setTitle("Guardar macro").setView(input)
            .setPositiveButton("GUARDAR") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Macro ${macros.size + 1}" }
                macros.add(name to pad.exportRecording().toString())
                prefs.edit().putString("items", encodeMacros()).apply()
                selected = macros.lastIndex
                prefs.edit().putInt("selected", selected).apply()
                refreshList()
                status.text = "Guardada: $name"
            }.setNegativeButton("CANCELAR", null).show()
    }

    private fun encodeMacros(): String {
        val array = JSONArray()
        macros.forEach { (name, data) -> array.put(JSONObject().put("name", name).put("data", data)) }
        return array.toString()
    }

    private fun loadMacros() {
        macros.clear()
        selected = prefs.getInt("selected", -1)
        speed = prefs.getFloat("speed", 1f)
        val array = try { JSONArray(prefs.getString("items", "[]")) } catch (_: Exception) { JSONArray() }
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            macros.add(item.optString("name") to item.optString("data"))
        }
        refreshList()
    }

    private fun refreshList() {
        macroList.removeAllViews()
        macros.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(Button(this).apply {
                text = (if (selected == index) "✓ " else "") + item.first
                setOnClickListener { selected = index; prefs.edit().putInt("selected", selected).apply(); refreshList() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply {
                text = "BORRAR"
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity).setMessage("¿Borrar ${item.first}?")
                        .setPositiveButton("BORRAR") { _, _ ->
                            macros.removeAt(index)
                            selected = when { macros.isEmpty() -> -1; selected == index -> -1; selected > index -> selected - 1; else -> selected }
                            prefs.edit().putString("items", encodeMacros()).putInt("selected", selected).apply(); refreshList()
                        }.setNegativeButton("CANCELAR", null).show()
                }
            })
            macroList.addView(row)
        }
    }

    private fun playSelected() {
        if (selected !in macros.indices) {
            Toast.makeText(this, "Selecciona una macro", Toast.LENGTH_SHORT).show()
            return
        }
        val service = MacroAccessibilityService.instance
        if (service == null) {
            Toast.makeText(this, "Activa Swipe Macro en Accesibilidad", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        service.playMacro(macros[selected].second, speed, prefs.getBoolean("loop", false))
        status.text = "Reproduciendo: ${macros[selected].first} · ${speed}x"
    }

    private class GesturePad(context: Context) : View(context) {
        private val paint = Paint(3).apply { color = Color.rgb(255, 205, 35); strokeWidth = 5f; style = Paint.Style.STROKE }
        private val path = android.graphics.Path()
        private val strokes = JSONArray()
        private var points = JSONArray()
        private var startAt = 0L
        private var previousEnd = 0L
        private var originX = 0
        private var originY = 0
        private var recordingEnabled = false
        fun setRecording(enabled: Boolean) { recordingEnabled = enabled }
        init { setBackgroundColor(Color.rgb(42, 42, 42)) }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawPath(path, paint)
            val label = Paint(3).apply { color = Color.LTGRAY; textSize = 13f }
            canvas.drawText("ÁREA DE GRABACIÓN · desliza o toca aquí", 12f, 22f, label)
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!recordingEnabled) return true
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                path.reset(); points = JSONArray()
                val loc = IntArray(2); getLocationOnScreen(loc); originX = loc[0]; originY = loc[1]
                startAt = SystemClock.elapsedRealtime()
                addPoint(event.x, event.y); path.moveTo(event.x, event.y); invalidate()
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                for (i in 0 until event.historySize) {
                    path.lineTo(event.getHistoricalX(i), event.getHistoricalY(i))
                    addPoint(event.getHistoricalX(i), event.getHistoricalY(i))
                }
                path.lineTo(event.x, event.y); addPoint(event.x, event.y); invalidate()
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                addPoint(event.x, event.y)
                strokes.put(JSONObject().put("gap", if (previousEnd == 0L) 0 else (startAt - previousEnd).coerceAtLeast(0)).put("points", points))
                previousEnd = SystemClock.elapsedRealtime()
                invalidate()
                return true
            }
            return true
        }
        private fun addPoint(x: Float, y: Float) {
            points.put(JSONObject().put("x", originX + x).put("y", originY + y).put("t", SystemClock.elapsedRealtime()))
        }
        fun clearRecording() { while (strokes.length() > 0) strokes.remove(strokes.length() - 1); previousEnd = 0L; path.reset(); invalidate() }
        fun recordedCount() = strokes.length()
        fun exportRecording() = strokes
    }
}
