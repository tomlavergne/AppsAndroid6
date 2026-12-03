package fr.messages.data

import android.content.Context
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Indice dans ThemeMode : 0 = sombre, 1 = clair, 2 = système. */
    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) = sp.edit().putInt("theme", v).apply()

    /** Couleur d'accent (clé de core.ui.Accent), blanc par défaut. */
    var accent: String
        get() = sp.getString("accent", "white")!!
        set(v) = sp.edit().putString("accent", v).apply()

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(theme) { ThemeMode.DARK })

    /** SIM d'envoi par défaut ; -1 = celle choisie dans les réglages d'Android. */
    var defaultSim: Int
        get() = sp.getInt("default_sim", -1)
        set(v) = sp.edit().putInt("default_sim", v).apply()

    /** Demander un accusé de réception pour chaque SMS. */
    var deliveryReports: Boolean
        get() = sp.getBoolean("delivery_reports", false)
        set(v) = sp.edit().putBoolean("delivery_reports", v).apply()

    /** Au-delà de ce nombre de SMS, le message part en un seul MMS ; 0 = jamais. */
    var mmsAfter: Int
        get() = sp.getInt("mms_after", 0)
        set(v) = sp.edit().putInt("mms_after", v).apply()

    /** Remplacer les caractères hors alphabet GSM (ê, œ, ’…) pour garder 160 caractères par SMS. */
    var simplify: Boolean
        get() = sp.getBoolean("simplify", false)
        set(v) = sp.edit().putBoolean("simplify", v).apply()

    /** Compteur de caractères sous la zone de saisie. */
    var counter: Boolean
        get() = sp.getBoolean("counter", true)
        set(v) = sp.edit().putBoolean("counter", v).apply()

    /** Toutes les valeurs, pour la sauvegarde. */
    fun export(): Map<String, Any?> = sp.all.filterKeys { it in KEYS }

    fun import(values: Map<String, Any?>) {
        val e = sp.edit()
        values.filterKeys { it in KEYS }.forEach { (k, v) ->
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putInt(k, v.toInt())
                is String -> e.putString(k, v)
            }
        }
        e.apply()
    }

    private companion object {
        val KEYS = setOf("theme", "accent", "delivery_reports", "mms_after", "simplify", "counter")
    }
}
