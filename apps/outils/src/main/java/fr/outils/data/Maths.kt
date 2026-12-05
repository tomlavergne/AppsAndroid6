package fr.outils.data

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Angles en degrés. */
object Angles {
    /** Ramené entre 0 (inclus) et 360 (exclu). */
    fun norm(d: Float): Float = ((d % 360f) + 360f) % 360f

    /** Écart signé le plus court de [from] à [to], entre -180 et 180. */
    fun diff(from: Float, to: Float): Float {
        val d = norm(to - from)
        return if (d > 180f) d - 360f else d
    }

    /** Lissage d'un cap (passe sans saut de 359° à 0°) ; [k] entre 0 (figé) et 1 (brut). */
    fun smooth(prev: Float, next: Float, k: Float): Float = norm(prev + diff(prev, next) * k)

    /** Lissage d'une valeur ordinaire. */
    fun lerp(prev: Float, next: Float, k: Float): Float = prev + (next - prev) * k
}

/** Boussole : points cardinaux en français. */
object Compass {
    private val POINTS = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    private val NAMES = arrayOf("Nord", "Nord-est", "Est", "Sud-est", "Sud", "Sud-ouest", "Ouest", "Nord-ouest")

    fun point(deg: Float): String = POINTS[((Angles.norm(deg) + 22.5f) / 45f).toInt() % 8]
    fun name(deg: Float): String = NAMES[((Angles.norm(deg) + 22.5f) / 45f).toInt() % 8]

    /** « 12° NE » */
    fun label(deg: Float): String = "${Angles.norm(deg).roundToInt() % 360}° ${point(deg)}"
}

/** Niveau et inclinomètre, à partir de la pesanteur (x vers la droite, y vers le haut, z hors de l'écran). */
object Tilt {
    /** Téléphone à plat : inclinaisons gauche-droite et avant-arrière, en degrés. */
    fun flat(gx: Float, gy: Float, gz: Float): Pair<Float, Float> {
        val roll = Math.toDegrees(atan2(gx.toDouble(), gz.toDouble())).toFloat()
        val pitch = Math.toDegrees(atan2(gy.toDouble(), gz.toDouble())).toFloat()
        return roll to pitch
    }

    /** Le téléphone est-il plutôt à plat (écran vers le ciel ou le sol) ? */
    fun isFlat(gx: Float, gy: Float, gz: Float): Boolean = abs(gz) > sqrt(gx * gx + gy * gy)

    /**
     * Téléphone debout, posé sur un de ses bords : angle de ce bord avec l'horizontale,
     * de 0 (bien droit) à ±90 ; positif quand il penche vers la droite.
     */
    fun edge(gx: Float, gy: Float): Float = Math.toDegrees(atan2(gx.toDouble(), gy.toDouble())).toFloat()

    /** Téléphone posé à plat sur une surface : pente de cette surface (0 = horizontale), de 0 à 90. */
    fun surface(gx: Float, gy: Float, gz: Float): Float {
        val g = sqrt(gx * gx + gy * gy + gz * gz)
        if (g < 1e-3f) return 0f
        return Math.toDegrees(kotlin.math.acos((abs(gz) / g).toDouble().coerceIn(0.0, 1.0))).toFloat()
    }

    /** Angle de la pente sous un bord long (inclinomètre) : 0 à 90, quel que soit le côté. */
    fun slope(gx: Float, gy: Float): Float {
        val a = abs(edge(gx, gy))
        return if (a > 90f) 180f - a else a
    }
}

/** Rapporteur : angle entre deux branches issues d'un même sommet. */
object Protractor {
    /** Angle entre les vecteurs (x1, y1) et (x2, y2), de 0 à 180. */
    fun between(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val a = Math.toDegrees(atan2(y1.toDouble(), x1.toDouble()) - atan2(y2.toDouble(), x2.toDouble())).toFloat()
        val n = Angles.norm(a)
        return if (n > 180f) 360f - n else n
    }
}

/** Sonomètre : niveau en dB à partir du signal du micro (valeur approchée, le micro n'est pas étalonné). */
object Sound {
    /** Décalage entre le niveau numérique (dBFS) et le niveau sonore (dB SPL) d'un micro de téléphone typique. */
    const val DEFAULT_OFFSET = 94f

    /** Niveau efficace (RMS) d'un bloc d'échantillons 16 bits. */
    fun rms(samples: ShortArray, n: Int): Double {
        if (n <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until n) { val v = samples[i].toDouble(); sum += v * v }
        return sqrt(sum / n)
    }

    /** dB pleine échelle (0 = le plus fort), -100 pour le silence numérique. */
    fun dbfs(rms: Double): Float = if (rms < 1e-3) -100f else (20 * log10(rms / 32768.0)).toFloat()

    fun spl(rms: Double, offset: Float = DEFAULT_OFFSET): Float = (dbfs(rms) + offset).coerceIn(0f, 140f)

    /** Repère de niveau. */
    fun describe(db: Float): String = when {
        db < 30 -> "Très calme (chambre la nuit)"
        db < 45 -> "Calme (bibliothèque)"
        db < 60 -> "Modéré (bureau, conversation à voix basse)"
        db < 70 -> "Conversation"
        db < 80 -> "Bruyant (rue animée, aspirateur)"
        db < 90 -> "Très bruyant (fatigue au bout de quelques heures)"
        db < 100 -> "Dangereux à la longue (moto, tondeuse)"
        else -> "Très dangereux (concert, marteau-piqueur)"
    }

    /** Minimum, maximum et moyenne énergétique (Leq) d'une mesure. */
    class Stats {
        var min = Float.MAX_VALUE; private set
        var max = 0f; private set
        private var energy = 0.0
        private var count = 0

        fun add(db: Float) {
            if (db < min) min = db
            if (db > max) max = db
            energy += Math.pow(10.0, db / 10.0)
            count++
        }

        val avg: Float get() = if (count == 0) 0f else (10 * log10(energy / count)).toFloat()
        val empty get() = count == 0

        fun reset() { min = Float.MAX_VALUE; max = 0f; energy = 0.0; count = 0 }
    }
}

/** Règle : pixels par millimètre, avec un réglage fin (carte bancaire de 85,60 mm). */
object Ruler {
    const val CARD_MM = 85.60f

    fun pxPerMm(dpi: Float, scale: Float = 1f): Float = dpi / 25.4f * scale

    /** Échelle telle que [cardPx] pixels fassent [CARD_MM] millimètres. */
    fun scaleFromCard(cardPx: Float, dpi: Float): Float = cardPx / (CARD_MM * dpi / 25.4f)

    /** « 4,2 cm », « 1,65 po » */
    fun cm(mm: Float): String = "%.1f cm".format(mm / 10f).replace('.', ',')
    fun inches(mm: Float): String = "%.2f po".format(mm / 25.4f).replace('.', ',')
}

/** Loupe : zone du capteur à garder pour un zoom numérique, centrée. */
object Zoom {
    data class Crop(val left: Int, val top: Int, val width: Int, val height: Int)

    fun crop(sensorW: Int, sensorH: Int, zoom: Float): Crop {
        val z = maxOf(1f, zoom)
        val w = (sensorW / z).toInt()
        val h = (sensorH / z).toInt()
        return Crop((sensorW - w) / 2, (sensorH - h) / 2, w, h)
    }
}
