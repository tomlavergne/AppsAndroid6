package fr.musique.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import fr.musique.data.Prefs

/** Égaliseur et renforcement des basses du système, attachés à la session audio du lecteur. */
class AudioFx(private val prefs: Prefs, private val sessionId: Int) {
    var eq: Equalizer? = null
        private set
    private var bass: BassBoost? = null

    val available get() = eq != null
    val bassAvailable get() = bass != null

    init { ensure() }

    /** Certains appareils refusent de créer l'effet avant le premier son : on retente au besoin. */
    fun ensure() {
        if (eq == null) eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        if (bass == null) bass = runCatching { BassBoost(0, sessionId).takeIf { it.strengthSupported } }.getOrNull()
        apply()
    }

    fun apply() {
        eq?.let { e ->
            runCatching {
                val preset = prefs.eqPreset
                if (preset >= 0 && preset < e.numberOfPresets) {
                    e.usePreset(preset.toShort())
                } else {
                    val levels = prefs.eqLevels
                    for (b in 0 until e.numberOfBands) e.setBandLevel(b.toShort(), (levels.getOrNull(b) ?: 0).toShort())
                }
                e.enabled = prefs.eqEnabled
            }
        }
        bass?.let { b ->
            runCatching {
                b.setStrength(prefs.bassBoost.coerceIn(0, 1000).toShort())
                b.enabled = prefs.eqEnabled && prefs.bassBoost > 0
            }
        }
    }

    val bands: Int get() = eq?.numberOfBands?.toInt() ?: 0
    val range: IntRange get() = eq?.bandLevelRange?.let { it[0].toInt()..it[1].toInt() } ?: (-1500..1500)
    fun centerHz(band: Int): Int = (eq?.getCenterFreq(band.toShort()) ?: 0) / 1000
    fun level(band: Int): Int = runCatching { eq?.getBandLevel(band.toShort())?.toInt() }.getOrNull() ?: 0
    val presets: List<String>
        get() = eq?.let { e -> (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) } } ?: emptyList()

    fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        eq = null
        bass = null
    }
}
