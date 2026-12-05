package fr.lampe.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import fr.lampe.App
import fr.lampe.R
import fr.lampe.data.CamFlash
import fr.lampe.data.Light
import fr.lampe.data.LightService
import fr.lampe.data.Signal
import fr.lampe.data.Torch
import fr.suite.core.ui.Accent
import kotlin.math.roundToInt

/** Ouvrir l'app allume la lampe. Gros bouton, modes Fixe / Stroboscope / SOS, intensité, écran blanc. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: fr.lampe.databinding.ActivityMainBinding
    private val prefs get() = App.instance.prefs
    private var hasFlash = false
    private val update: () -> Unit = { render() }
    private val notif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    /** Caméra accordée : le stroboscope en cours repart par la caméra, bien plus vite. */
    private val cameraPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok && Light.on && Light.mode != Light.Mode.STEADY) LightService.refresh(this)
        showHz()
    }

    private fun openAppSettings() {
        startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = fr.lampe.databinding.ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, s.top, v.paddingRight, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        hasFlash = Torch.id(this) != null
        b.power.setOnClickListener {
            if (!hasFlash) { openScreen(); return@setOnClickListener }
            if (Light.on) LightService.off(this) else LightService.on(this, selectedMode())
        }
        b.screen.setOnClickListener { openScreen() }
        b.modes.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val mode = modeOf(id)
            if (Light.on && mode != Light.mode) LightService.on(this, mode)
            render()
        }
        b.fastCam.setOnClickListener {
            if (prefs.askedCamera && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) openAppSettings()
            else { prefs.askedCamera = true; cameraPerm.launch(Manifest.permission.CAMERA) }
        }
        prefs.hz = Signal.SPEEDS[Signal.speedIndex(prefs.hz)] // ancienne vitesse hors des crans : la plus proche
        b.hz.valueTo = Signal.SPEEDS.lastIndex.toFloat()
        b.hz.value = Signal.speedIndex(prefs.hz).toFloat()
        b.hz.setLabelFormatter { Signal.SPEEDS[it.toInt()].toString() }
        b.hz.addOnChangeListener { _, v, fromUser ->
            if (!fromUser) return@addOnChangeListener
            prefs.hz = Signal.SPEEDS[v.toInt()]
            showHz()
            if (Light.on && Light.mode == Light.Mode.STROBE) LightService.refresh(this)
        }
        val levels = Torch.levels(this)
        if (levels > 1) {
            b.level.valueTo = levels.toFloat()
            b.level.value = (if (prefs.level in 1..levels) prefs.level else levels).toFloat()
            b.level.addOnChangeListener { _, v, fromUser ->
                if (!fromUser) return@addOnChangeListener
                prefs.level = v.toInt()
                if (Light.on) LightService.refresh(this)
            }
        }
        b.level.isVisible = levels > 1
        b.levelLabel.isVisible = levels > 1
        showHz()
        if (Light.on) b.modes.check(idOf(Light.mode))
        if (savedInstanceState == null) turnOnAtLaunch(intent)
        askNotifications()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        turnOnAtLaunch(intent)
    }

    /** Ouverte depuis l'icône : la lumière tout de suite (pas depuis la notification). */
    private fun turnOnAtLaunch(i: Intent?) {
        if (i?.action != Intent.ACTION_MAIN || !hasFlash || Light.on) return
        b.modes.check(R.id.modeSteady)
        LightService.on(this, Light.Mode.STEADY)
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !LightService.notifGranted(this) && !prefs.askedNotif) {
            prefs.askedNotif = true
            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStart() {
        super.onStart()
        Light.listen(update)
        render()
    }

    override fun onStop() {
        super.onStop()
        Light.unlisten(update)
    }

    private fun selectedMode() = modeOf(b.modes.checkedButtonId)
    private fun modeOf(id: Int) = when (id) { R.id.modeStrobe -> Light.Mode.STROBE; R.id.modeSos -> Light.Mode.SOS; else -> Light.Mode.STEADY }
    private fun idOf(m: Light.Mode) = when (m) { Light.Mode.STROBE -> R.id.modeStrobe; Light.Mode.SOS -> R.id.modeSos; Light.Mode.STEADY -> R.id.modeSteady }

    private fun showHz() {
        val hz = prefs.hz
        val real = Light.actualHz
        // Le flash ne suit pas toujours : on dit honnêtement la vitesse atteinte.
        val lag = Light.on && Light.mode == Light.Mode.STROBE && real > 0f && real < hz * 0.85f
        b.hzLabel.text = "Vitesse : $hz éclair${if (hz > 1) "s" else ""} par seconde" +
            if (lag) "\nLe flash de ce téléphone n'en fait que ${real.roundToInt()}" else ""
        // Flash lent sans la caméra : proposer de l'autoriser (rien n'est filmé).
        b.fastCam.isVisible = lag && !Light.viaCamera && !CamFlash.allowed(this)
    }

    private fun render() {
        val on = Light.on
        b.power.isActivated = on
        b.powerIcon.setColorFilter(
            if (on) com.google.android.material.color.MaterialColors.getColor(b.power, com.google.android.material.R.attr.colorOnPrimary)
            else getColor(fr.suite.core.ui.R.color.on_bg),
        )
        b.power.contentDescription = if (on) "Éteindre" else "Allumer"
        b.state.text = when {
            !hasFlash -> "Pas de flash"
            !on -> "Éteinte"
            Light.mode == Light.Mode.STROBE -> "Stroboscope"
            Light.mode == Light.Mode.SOS -> "SOS"
            else -> "Allumée"
        }
        b.hint.text = when {
            !hasFlash -> "Ce téléphone n'a pas de flash.\nL'écran blanc peut éclairer à sa place."
            on -> "Reste allumée si tu quittes l'app"
            else -> "Touche le bouton pour allumer"
        }
        b.controls.isVisible = hasFlash
        val strobe = selectedMode() == Light.Mode.STROBE
        b.hz.isVisible = strobe
        b.hzLabel.isVisible = strobe
        if (strobe) showHz() else b.fastCam.isVisible = false
    }

    private fun openScreen() = startActivity(Intent(this, ScreenActivity::class.java))

    companion object {
        const val ACTION_SHOW = "fr.lampe.action.SHOW"
    }
}
