package fr.lecture.reader

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

/**
 * Messages de reader.js vers l'app (window.Native). Le WebView les appelle sur un fil à part :
 * ils sont renvoyés sur le fil principal. [gen] identifie le chargement de chapitre émetteur,
 * pour ignorer un message tardif de la page précédente.
 */
class Bridge(private val host: Host) {
    interface Host {
        fun onReady(gen: Int)
        fun onPage(json: String)
        fun onBoundary(dir: Int, gen: Int)
        fun onTap(zone: Int)
        fun onSwipe(dir: Int)
        fun onLink(url: String)
        fun onExternal(url: String)
        fun onHighlightTap(id: String)
    }

    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface fun ready(gen: Int) { main.post { host.onReady(gen) } }
    @JavascriptInterface fun page(json: String) { main.post { host.onPage(json) } }
    @JavascriptInterface fun boundary(dir: Int, gen: Int) { main.post { host.onBoundary(dir, gen) } }
    @JavascriptInterface fun tap(zone: Int) { main.post { host.onTap(zone) } }
    @JavascriptInterface fun swipe(dir: Int) { main.post { host.onSwipe(dir) } }
    @JavascriptInterface fun link(url: String) { main.post { host.onLink(url) } }
    @JavascriptInterface fun external(url: String) { main.post { host.onExternal(url) } }
    @JavascriptInterface fun highlight(id: String) { main.post { host.onHighlightTap(id) } }
}
