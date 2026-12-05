package fr.outils.ui

import android.Manifest
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import fr.outils.cam.CameraPreview
import fr.outils.data.Tilt

/**
 * Rapporteur, trois façons :
 * - Posé : le téléphone sur la tranche contre une pente, ou à plat dessus ;
 * - Écran : deux branches à placer au doigt ;
 * - Caméra : les mêmes branches sur l'image de la caméra.
 */
class ProtractorActivity : ToolActivity(), SensorEventListener {
    private lateinit var sm: SensorManager
    private var gravity: Sensor? = null
    private val g = FloatArray(3)
    private var started = false
    private var held = false
    private var mode = 0
    private var cam: CameraPreview? = null
    private val bubble by lazy { BubbleView(this) }
    private lateinit var holdButton: MaterialButton
    private lateinit var hint: android.widget.TextView
    private var lastShown = 0L

    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) show(2) else { hint.text = "La caméra n'est pas autorisée."; show(1) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Rapporteur"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sm = getSystemService(SENSOR_SERVICE) as SensorManager
        gravity = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        value("0°")
        hint = footerText("")
        holdButton = footerButton("Figer") { held = !held; it.text = if (held) "Reprendre" else "Figer" }
        val group = MaterialButtonToggleGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        listOf("Posé", "Écran", "Caméra").forEachIndexed { i, label ->
            group.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                id = View.generateViewId(); text = label; tag = i
                setPadding((4 * dp).toInt(), paddingTop, (4 * dp).toInt(), paddingBottom); maxLines = 1
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        b.footer.addView(group, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * dp).toInt() })
        group.addOnButtonCheckedListener { g, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val m = g.findViewById<View>(id).tag as Int
            if (m == 2 && !granted(Manifest.permission.CAMERA)) camPerm.launch(Manifest.permission.CAMERA) else show(m)
        }
        mode = savedInstanceState?.getInt("mode") ?: 0
        if (mode == 2 && !granted(Manifest.permission.CAMERA)) mode = 0
        group.check(group.getChildAt(mode).id)
        show(mode)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("mode", mode)
    }

    private fun show(m: Int) {
        mode = m
        cam?.stop(); cam = null
        held = false
        sub("")
        holdButton.text = "Figer"
        holdButton.visibility = if (m == 0) View.VISIBLE else View.GONE
        when (m) {
            0 -> {
                content(bubble)
                hint.text = "Pose le téléphone sur la tranche contre la pente, ou à plat dessus."
                if (gravity == null) message("Ce téléphone n'a pas d'accéléromètre.")
            }
            1 -> {
                val p = ProtractorView(this)
                p.onAngle = { value(ProtractorView.label(it)) }
                content(p)
                hint.text = "Pose l'objet sur l'écran ; fais glisser les branches et le sommet."
            }
            2 -> {
                val frame = FrameLayout(this)
                val tv = TextureView(this)
                frame.addView(tv)
                val p = ProtractorView(this).apply { overCamera = true; onAngle = { value(ProtractorView.label(it)) } }
                frame.addView(p)
                content(frame)
                hint.text = "Vise l'objet et aligne les branches sur ses bords."
                val c = CameraPreview(this, tv)
                c.onError = { hint.text = it }
                cam = c
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) c.start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        gravity?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        cam?.start()
    }

    override fun onPause() {
        sm.unregisterListener(this)
        cam?.stop()
        super.onPause()
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (mode != 0 || held) return
        for (i in 0..2) g[i] = if (!started) e.values[i] else g[i] + 0.25f * (e.values[i] - g[i])
        started = true
        val flat = Tilt.isFlat(g[0], g[1], g[2])
        val angle = if (flat) Tilt.surface(g[0], g[1], g[2]) else Tilt.slope(g[0], g[1])
        bubble.show(false, if (flat) angle else Tilt.edge(g[0], g[1]).let { if (it > 90f) it - 180f else if (it < -90f) it + 180f else it }, 0f)
        val now = System.currentTimeMillis()
        if (now - lastShown < 100) return
        lastShown = now
        value(ProtractorView.label(angle))
        sub(if (flat) "À plat : pente de la surface" else "Sur la tranche : pente sous le bord")
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
}
