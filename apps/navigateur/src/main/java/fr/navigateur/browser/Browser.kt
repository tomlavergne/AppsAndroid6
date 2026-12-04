package fr.navigateur.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import fr.navigateur.App
import fr.navigateur.data.Errors
import fr.navigateur.data.SavedTab
import fr.navigateur.data.Tabs
import fr.navigateur.data.Url
import fr.suite.core.ui.ThemeMode
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File

/**
 * Le moteur (GeckoRuntime, un seul par app) et les onglets. Vit aussi longtemps que l'app : l'écran
 * ([host]) s'y attache et s'en détache, les pages continuent de vivre.
 */
class Browser(private val ctx: Context) {
    private val app get() = App.instance
    private val main = Handler(Looper.getMainLooper())

    /** Ce que l'écran doit traiter : invites, téléchargements, plein écran, liens vers d'autres apps. */
    interface Host {
        val prompts: GeckoSession.PromptDelegate
        fun onTabChanged(tab: Tab)
        fun onTabsChanged()
        fun onDownload(tab: Tab, response: WebResponse)
        fun onContextMenu(tab: Tab, element: GeckoSession.ContentDelegate.ContextElement)
        fun onFullScreen(tab: Tab, full: Boolean)
        fun openExternal(uri: String): Boolean
        fun onReader(tab: Tab, article: JSONObject?)
    }

    var host: Host? = null

    val runtime: GeckoRuntime by lazy { GeckoRuntime.create(ctx, settings()) }

    val tabs = mutableListOf<Tab>()
    var current: Tab? = null
        private set
    private var nextId = 1L
    private var reader: WebExtension? = null
    var adBlocker: WebExtension? = null
        private set

    // --- Réglages du moteur ---

    private fun darkPages() = when (app.prefs.themeMode) {
        ThemeMode.DARK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
        ThemeMode.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        ThemeMode.SYSTEM -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
    }

    private fun cookies() = if (app.prefs.blockThirdPartyCookies) ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
    else ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS

    private fun antiTracking() = if (app.prefs.blocker) ContentBlocking.AntiTracking.STRICT else ContentBlocking.AntiTracking.DEFAULT
    private fun etp() = if (app.prefs.blocker) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT

    private fun settings() = GeckoRuntimeSettings.Builder()
        .locales(arrayOf("fr-FR", "fr", "en-US", "en"))
        .preferredColorScheme(darkPages())
        .consoleOutput(false)
        .aboutConfigEnabled(false)
        .contentBlocking(
            ContentBlocking.Settings.Builder()
                .antiTracking(antiTracking())
                .enhancedTrackingProtectionLevel(etp())
                .strictSocialTrackingProtection(app.prefs.blocker)
                .cookieBehavior(cookies())
                .cookieBehaviorPrivateMode(cookies())
                .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
                .build(),
        )
        .build()

    /** Après un changement dans les Réglages ou de thème de la suite. */
    fun applySettings() {
        val s = runtime.settings
        s.setPreferredColorScheme(darkPages())
        s.contentBlocking
            .setAntiTracking(antiTracking())
            .setEnhancedTrackingProtectionLevel(etp())
            .setStrictSocialTrackingProtection(app.prefs.blocker)
            .setCookieBehavior(cookies())
            .setCookieBehaviorPrivateMode(cookies())
        setupAdBlocker()
    }

    // --- Extensions : mode lecture (intégrée) et uBlock Origin (installée depuis l'APK) ---

    fun startExtensions() {
        val c = runtime.webExtensionController
        c.promptDelegate = object : WebExtensionController.PromptDelegate {
            // Seules nos deux extensions sont installées, et uniquement par l'app.
            override fun onInstallPromptRequest(
                extension: WebExtension, permissions: Array<String>, origins: Array<String>, dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> =
                GeckoResult.fromValue(WebExtension.PermissionPromptResponse(extension.id == UBLOCK_ID, true, false))
        }
        c.ensureBuiltIn("resource://android/assets/reader/", READER_ID).accept({ ext ->
            if (ext == null) return@accept
            main.post {
                reader = ext
                runCatching { c.setAllowedInPrivateBrowsing(ext, true) }
                tabs.forEach { t -> t.session?.let { listenReader(t, it) } }
            }
        }, { /* sans mode lecture, le reste fonctionne */ })
        setupAdBlocker()
    }

    /** uBlock Origin : installé au premier lancement (fichier signé par Mozilla, livré dans l'APK), activé selon le réglage. */
    private fun setupAdBlocker() {
        val c = runtime.webExtensionController
        c.list().accept({ list ->
            main.post {
                val found = list?.firstOrNull { it.id == UBLOCK_ID }
                if (found == null) {
                    if (app.prefs.blocker) installAdBlocker()
                    return@post
                }
                adBlocker = found
                val enabled = found.metaData.enabled
                if (app.prefs.blocker && !enabled) c.enable(found, WebExtensionController.EnableSource.USER)
                if (!app.prefs.blocker && enabled) c.disable(found, WebExtensionController.EnableSource.USER)
            }
        }, {})
    }

    /** Une seule installation à la fois : au démarrage, setupAdBlocker est appelé deux fois (moteur prêt, puis onResume). */
    private var installingAdBlocker = false

    private fun installAdBlocker() {
        if (installingAdBlocker) return
        installingAdBlocker = true
        val file = File(ctx.cacheDir, "ublock.xpi")
        runCatching { ctx.assets.open("ublock.xpi").use { i -> file.outputStream().use { i.copyTo(it) } } }
            .onFailure { installingAdBlocker = false; return }
        val c = runtime.webExtensionController
        c.install("file://" + file.absolutePath).accept({ ext ->
            file.delete()
            main.post {
                installingAdBlocker = false
                adBlocker = ext
                if (ext != null) runCatching { c.setAllowedInPrivateBrowsing(ext, true) }
            }
        }, { e ->
            file.delete()
            main.post { installingAdBlocker = false }
            Log.w("Navigateur", "uBlock Origin non installé", e)
        })
    }

    private fun listenReader(tab: Tab, s: GeckoSession) {
        val ext = reader ?: return
        s.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                tab.readerPort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val o = message as? JSONObject
                        main.post { host?.onReader(tab, o?.takeIf { it.optBoolean("ok") }) }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (tab.readerPort == port) tab.readerPort = null
                    }
                })
            }
        }, "reader")
    }

    /** Demande l'article de la page au script de lecture ; la réponse arrive par [Host.onReader]. */
    fun extractArticle(tab: Tab): Boolean {
        val port = tab.readerPort ?: return false
        return runCatching { port.postMessage(JSONObject().put("action", "extract")); true }.getOrDefault(false)
    }

    // --- Onglets ---

    fun restore() {
        if (tabs.isNotEmpty()) return
        val (saved, index) = Tabs.read(app.prefs.tabs)
        saved.forEach { tabs += Tab(nextId++, false, it.url, it.title) }
        if (tabs.isEmpty()) tabs += Tab(nextId++, false)
        select(tabs[index.coerceIn(0, tabs.size - 1)])
    }

    fun save() {
        val normal = tabs.filter { !it.private }
        val cur = normal.indexOf(current).coerceAtLeast(0)
        app.prefs.tabs = Tabs.write(normal.map { SavedTab(it.url, it.title) }, cur)
    }

    fun newTab(url: String = "", private: Boolean = false, select: Boolean = true, session: GeckoSession? = null, after: Tab? = null): Tab {
        val t = Tab(nextId++, private, url)
        val pos = after?.let { tabs.indexOf(it) + 1 }?.takeIf { it > 0 } ?: tabs.size
        tabs.add(pos, t)
        if (session != null) attach(t, session)
        if (select) select(t) else host?.onTabsChanged()
        save()
        return t
    }

    fun select(t: Tab) {
        if (current != t) current?.session?.setActive(false)
        current = t
        val s = ensureSession(t)
        s.setActive(true)
        host?.onTabsChanged()
        save()
    }

    fun close(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        tabs.removeAt(i)
        if (current == t) {
            current = null
            // L'onglet suivant s'affiche avant que la session fermée ne quitte l'écran.
            if (tabs.isEmpty()) {
                newTab()
            } else {
                // Le voisin du même genre (privé ou non) d'abord, plutôt à gauche.
                val next = (i - 1 downTo 0).map { tabs[it] }.firstOrNull { it.private == t.private }
                    ?: (i until tabs.size).map { tabs[it] }.firstOrNull { it.private == t.private }
                    ?: tabs[(i - 1).coerceIn(0, tabs.size - 1)]
                select(next)
            }
        } else {
            host?.onTabsChanged()
        }
        t.session?.close()
        t.session = null
        save()
    }

    fun closeAll(private: Boolean) {
        val gone = tabs.filter { it.private == private }
        tabs.removeAll(gone)
        if (current?.private == private) {
            current = null
            if (tabs.isEmpty()) newTab() else select(tabs.last())
        } else {
            host?.onTabsChanged()
        }
        gone.forEach { it.session?.close(); it.session = null }
        save()
    }

    fun load(t: Tab, url: String) {
        if (url.isEmpty()) return
        t.url = url
        t.reader = false
        val s = t.session
        if (s == null) ensureSession(t) else { t.pending = url; s.loadUri(url) }
        host?.onTabChanged(t)
    }

    fun setDesktop(t: Tab, on: Boolean) {
        t.desktop = on
        val s = t.session ?: return
        s.settings.setUserAgentMode(if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        s.settings.setViewportMode(if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        if (!t.isHome) s.reload()
    }

    /** Protection contre le pistage désactivée pour ce site (exception gardée par le moteur). */
    fun trackingException(t: Tab): Boolean =
        t.permissions.any { it.permission == GeckoSession.PermissionDelegate.PERMISSION_TRACKING && it.value == ContentPermission.VALUE_ALLOW }

    fun setTrackingException(t: Tab, allow: Boolean) {
        val p = t.permissions.firstOrNull { it.permission == GeckoSession.PermissionDelegate.PERMISSION_TRACKING } ?: return
        runtime.storageController.setPermission(p, if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
        t.session?.reload()
    }

    private fun ensureSession(t: Tab): GeckoSession {
        t.session?.let { return it }
        val s = GeckoSession(
            GeckoSessionSettings.Builder()
                .usePrivateMode(t.private)
                .useTrackingProtection(true)
                .userAgentMode(if (t.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .build(),
        )
        attach(t, s)
        s.open(runtime)
        if (!t.isHome) { t.pending = t.url; s.loadUri(t.url) }
        return s
    }

    /** Branche les délégués du moteur sur un onglet. [s] peut venir du moteur lui-même (fenêtre ouverte par un site). */
    private fun attach(t: Tab, s: GeckoSession) {
        t.session = s
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                t.progress = 5
                changed(t)
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                t.progress = progress
                changed(t)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                t.progress = 100
                changed(t)
                save()
            }

            override fun onSecurityChange(session: GeckoSession, info: GeckoSession.ProgressDelegate.SecurityInformation) {
                t.secure = info.isSecure
                changed(t)
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<ContentPermission>, hasUserGesture: Boolean) {
                val u = url ?: ""
                if (u == "about:blank" && t.pending != null) return // page initiale de la session, avant l'adresse demandée
                t.pending = null
                if (u.startsWith("data:")) {
                    // Page de lecture ou d'erreur : l'adresse affichée reste celle du site.
                } else {
                    t.url = u
                    t.reader = false
                }
                t.permissions = perms
                changed(t)
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { t.canBack = canGoBack; changed(t) }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { t.canForward = canGoForward; changed(t) }

            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                if (Url.isInternal(request.uri)) return GeckoResult.allow()
                // tel:, mailto:, intent:… : l'app du téléphone qui sait les ouvrir.
                main.post { host?.openExternal(request.uri) }
                return GeckoResult.deny()
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                val n = GeckoSession(GeckoSessionSettings.Builder(session.settings).build())
                main.post { newTab(uri, t.private, select = true, session = n, after = t) }
                return GeckoResult.fromValue(n)
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String> {
                val dark = runtime.settings.preferredColorScheme != GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                val html = Errors.page(error.category, error.code, uri ?: "", dark)
                return GeckoResult.fromValue("data:text/html;charset=utf-8;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP))
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (t.reader) return
                t.title = title.orEmpty()
                changed(t)
                if (!t.private && Url.isWeb(t.url)) app.io { app.db.setTitle(t.url, t.title) }
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                main.post { host?.onDownload(t, response) }
            }

            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: GeckoSession.ContentDelegate.ContextElement) {
                host?.onContextMenu(t, element)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { host?.onFullScreen(t, fullScreen) }

            override fun onCloseRequest(session: GeckoSession) { main.post { close(t) } }

            // Processus de la page arrêté (mémoire, plantage) : on recharge proprement la page.
            override fun onCrash(session: GeckoSession) { main.post { revive(t) } }
            override fun onKill(session: GeckoSession) { main.post { revive(t) } }
        }
        s.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
                val top = flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL != 0
                val redirect = flags and (GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE or GeckoSession.HistoryDelegate.VISIT_REDIRECT_SOURCE_PERMANENT) != 0
                val error = flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR != 0
                if (t.private || !top || redirect || error || !Url.isWeb(url)) return GeckoResult.fromValue(false)
                app.io { app.db.visit(url, if (url == t.url) t.title else "") }
                return GeckoResult.fromValue(true)
            }
        }
        s.permissionDelegate = object : GeckoSession.PermissionDelegate {
            // Première version : aucun accès à la position, la caméra, le micro ou les notifications.
            override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> =
                GeckoResult.fromValue(
                    if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE) ContentPermission.VALUE_ALLOW
                    else ContentPermission.VALUE_DENY,
                )

            override fun onMediaPermissionRequest(
                session: GeckoSession, uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?, audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) = callback.reject()

            override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: GeckoSession.PermissionDelegate.Callback) =
                callback.reject()
        }
        host?.let { s.promptDelegate = it.prompts }
        listenReader(t, s)
    }

    private fun revive(t: Tab) {
        val old = t.session ?: return
        t.session = null
        runCatching { old.close() }
        val s = ensureSession(t)
        if (t == current) {
            s.setActive(true)
            host?.onTabsChanged()
        }
    }

    /** L'écran s'attache : il reçoit les invites de toutes les pages. */
    fun attachHost(h: Host) {
        host = h
        tabs.forEach { it.session?.promptDelegate = h.prompts }
    }

    fun detachHost(h: Host) {
        if (host != h) return
        host = null
        tabs.forEach { it.session?.promptDelegate = null }
    }

    private fun changed(t: Tab) {
        if (Looper.myLooper() == Looper.getMainLooper()) host?.onTabChanged(t) else main.post { host?.onTabChanged(t) }
    }

    companion object {
        const val UBLOCK_ID = "uBlock0@raymondhill.net"
        const val READER_ID = "lecture@navigateur.fr"
    }
}
