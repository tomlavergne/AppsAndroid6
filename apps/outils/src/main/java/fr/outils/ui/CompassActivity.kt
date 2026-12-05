package fr.outils.ui

import android.Manifest
import android.annotation.SuppressLint
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import fr.outils.data.Angles
import fr.outils.data.Compass
import kotlin.math.abs

/** Boussole : cap, nord vrai (déclinaison calculée avec la dernière position connue) ou magnétique. */
class CompassActivity : ToolActivity(), SensorEventListener {
    private lateinit var sm: SensorManager
    private var rotation: Sensor? = null
    private var accel: Sensor? = null
    private var magnet: Sensor? = null
    private val dial by lazy { DialView(this) }
    private lateinit var northText: android.widget.TextView
    private lateinit var northButton: MaterialButton

    private val r = FloatArray(9)
    private val remapped = FloatArray(9)
    private val orient = FloatArray(3)
    private var gravity: FloatArray? = null
    private var geomag: FloatArray? = null
    private var heading = Float.NaN
    private var declination: Float? = null
    private var lastShown = 0L

    private val locationPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) prefs.trueNorth = true
        updateNorth()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Boussole"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sm = getSystemService(SENSOR_SERVICE) as SensorManager
        rotation = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnet = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (magnet == null) {
            message("Ce téléphone n'a pas de capteur magnétique : la boussole ne peut pas fonctionner.")
            return
        }
        value("–")
        sub("")
        content(dial)
        northText = footerText("")
        northButton = footerButton("") { toggleNorth() }
    }

    override fun onResume() {
        super.onResume()
        if (magnet == null) return
        updateNorth()
        rotation?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        if (rotation == null) accel?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        // Toujours le capteur magnétique : sa précision dit s'il faut étalonner.
        sm.registerListener(this, magnet, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onPause() {
        super.onPause()
        sm.unregisterListener(this)
    }

    private fun toggleNorth() {
        if (!prefs.trueNorth && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            if (prefs.askedLocation && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)) { openAppSettings(); return }
            prefs.askedLocation = true
            locationPerm.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            return
        }
        prefs.trueNorth = !prefs.trueNorth
        updateNorth()
    }

    /** Déclinaison magnétique au lieu de la dernière position connue (aucune localisation n'est lancée). */
    @SuppressLint("MissingPermission")
    private fun updateNorth() {
        declination = null
        val allowed = granted(Manifest.permission.ACCESS_COARSE_LOCATION) || granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (prefs.trueNorth && allowed) {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            val loc = runCatching { lm.getProviders(false).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time } }.getOrNull()
            if (loc != null) {
                declination = GeomagneticField(loc.latitude.toFloat(), loc.longitude.toFloat(), loc.altitude.toFloat(), System.currentTimeMillis()).declination
            }
        }
        val d = declination
        northText.text = when {
            d != null -> "Nord vrai (déclinaison ${"%.1f".format(d).replace('.', ',')}°)"
            prefs.trueNorth && allowed -> "Nord magnétique : position inconnue pour corriger"
            else -> "Nord magnétique"
        }
        northButton.text = if (prefs.trueNorth && allowed) "Passer au nord magnétique" else "Passer au nord vrai"
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> SensorManager.getRotationMatrixFromVector(r, e.values)
            Sensor.TYPE_ACCELEROMETER -> { gravity = lowPass(e.values, gravity); return }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                geomag = lowPass(e.values, geomag)
                if (rotation != null) return
                val g = gravity ?: return
                if (!SensorManager.getRotationMatrix(r, null, g, geomag)) return
            }
            else -> return
        }
        // Téléphone tenu debout (écran face à soi) : le cap suit le dos du téléphone.
        val m = if (abs(r[8]) < 0.6f) {
            SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_X, SensorManager.AXIS_Z, remapped); remapped
        } else r
        SensorManager.getOrientation(m, orient)
        val az = Angles.norm(Math.toDegrees(orient[0].toDouble()).toFloat() + (declination ?: 0f))
        heading = if (heading.isNaN()) az else Angles.smooth(heading, az, 0.15f)
        dial.heading = heading
        val now = System.currentTimeMillis()
        if (now - lastShown > 120) {
            lastShown = now
            value(Compass.label(heading))
            if (!calibrate) sub(Compass.name(heading))
        }
    }

    private var calibrate = false

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        if (sensor.type != Sensor.TYPE_MAGNETIC_FIELD) return
        calibrate = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
        if (calibrate) sub("Peu précise : décris un 8 dans l'air avec le téléphone, loin du métal")
    }

    private fun lowPass(v: FloatArray, prev: FloatArray?): FloatArray {
        if (prev == null) return v.copyOf(3)
        for (i in 0..2) prev[i] = prev[i] + 0.2f * (v[i] - prev[i])
        return prev
    }
}
