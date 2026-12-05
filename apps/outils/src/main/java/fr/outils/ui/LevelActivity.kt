package fr.outils.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.WindowManager
import android.widget.PopupMenu
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.outils.data.Tilt
import kotlin.math.abs

/** Niveau à bulle : à plat (deux axes) ou debout sur un bord (un axe). Étalonnage sur une surface de référence. */
class LevelActivity : ToolActivity(), SensorEventListener {
    private lateinit var sm: SensorManager
    private var sensor: Sensor? = null
    private var gravitySensor = false
    private val bubble by lazy { BubbleView(this) }
    private val g = FloatArray(3)
    private var started = false
    private var flat = true
    private var rawX = 0f
    private var rawY = 0f
    private var lastShown = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Niveau"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sm = getSystemService(SENSOR_SERVICE) as SensorManager
        sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        gravitySensor = sensor != null
        if (sensor == null) sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) { message("Ce téléphone n'a pas d'accéléromètre : le niveau ne peut pas fonctionner."); return }
        value("0,0°")
        content(bubble)
        footerText("À plat : deux axes. Debout sur un bord : un axe.")
        b.menu.visibility = android.view.View.VISIBLE
        b.menu.setOnClickListener { v ->
            val m = PopupMenu(this, v)
            m.menu.add(0, 1, 0, "Étalonner")
            m.menu.add(0, 2, 1, "Effacer l'étalonnage")
            m.setOnMenuItemClickListener { if (it.itemId == 1) calibrate() else reset(); true }
            m.show()
        }
    }

    override fun onResume() {
        super.onResume()
        sensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onPause() {
        super.onPause()
        sm.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val k = if (gravitySensor) 0.5f else 0.15f
        for (i in 0..2) g[i] = if (!started) e.values[i] else g[i] + k * (e.values[i] - g[i])
        started = true
        flat = Tilt.isFlat(g[0], g[1], g[2])
        if (flat) {
            val (x, y) = Tilt.flat(g[0], g[1], g[2])
            rawX = x; rawY = y
            bubble.show(true, x - prefs.flatX, y - prefs.flatY)
        } else {
            rawX = Tilt.edge(g[0], g[1]).let { if (it > 90f) it - 180f else if (it < -90f) it + 180f else it }
            bubble.show(false, rawX - prefs.edge, 0f)
        }
        val now = System.currentTimeMillis()
        if (now - lastShown < 100) return
        lastShown = now
        value(if (flat) "${fmt(rawX - prefs.flatX)} · ${fmt(rawY - prefs.flatY)}" else fmt(rawX - prefs.edge))
        sub(if (flat) "À plat" else "Debout")
    }

    private fun fmt(d: Float) = "%.1f°".format(abs(d)).replace('.', ',')

    /** Le zéro devient la position actuelle : poser le téléphone sur une surface qu'on sait de niveau. */
    private fun calibrate() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Étalonner")
            .setMessage("Pose le téléphone ${if (flat) "à plat" else "debout"} sur une surface bien horizontale, puis touche « Étalonner ».")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Étalonner") { _, _ ->
                if (flat) { prefs.flatX = rawX; prefs.flatY = rawY } else prefs.edge = rawX
                Toast.makeText(this, "Étalonné", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun reset() {
        prefs.flatX = 0f; prefs.flatY = 0f; prefs.edge = 0f
        Toast.makeText(this, "Étalonnage effacé", Toast.LENGTH_SHORT).show()
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
}
