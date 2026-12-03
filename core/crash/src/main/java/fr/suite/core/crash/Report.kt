package fr.suite.core.crash

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rapport de plantage, sans aucune donnée personnelle : seuls les noms des exceptions et les lignes
 * de code. Les messages d'erreur sont écartés, car ils peuvent contenir un numéro, un nom, un texte…
 * Kotlin pur, testé sur JVM.
 */
object Report {
    const val MAX_FRAMES = 60

    /** Pile d'appels sans les messages : « java.lang.IllegalStateException », « at fr.x.Y.z(Y.kt:12) »… */
    fun trace(t: Throwable): List<String> {
        val out = ArrayList<String>()
        var cur: Throwable? = t
        val seen = HashSet<Throwable>()
        while (cur != null && seen.add(cur) && out.size < MAX_FRAMES) {
            out += (if (cur === t) "" else "Caused by: ") + cur.javaClass.name
            cur.stackTrace.take(MAX_FRAMES - out.size).forEach { out += "  at $it" }
            cur = cur.cause
        }
        return out
    }

    fun build(
        pkg: String,
        versionName: String,
        versionCode: Long,
        sdk: Int,
        device: String,
        thread: String,
        date: Long,
        t: Throwable,
    ): JSONObject = JSONObject()
        .put("package", pkg)
        .put("versionName", versionName)
        .put("versionCode", versionCode)
        .put("sdk", sdk)
        .put("device", device)
        .put("thread", thread)
        .put("date", date)
        .put("exception", t.javaClass.name)
        .put("trace", JSONArray(trace(t)))
}
