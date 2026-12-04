package fr.navigateur.browser

import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.WebExtension

/** Un onglet. Sa session (le moteur) n'est créée qu'à la première ouverture : les onglets gardés ne coûtent rien. */
class Tab(val id: Long, val private: Boolean, var url: String = "", var title: String = "") {
    var session: GeckoSession? = null
    var progress = 100
    var canBack = false
    var canForward = false
    var secure = false
    var desktop = false
    /** Ouvert par le lien d'une autre app : Retour, en haut de l'historique, ferme l'onglet et y revient. */
    var fromApp = false
    /** Adresse demandée au moteur et pas encore affichée : l'about:blank initial d'une session neuve ne la remplace pas. */
    var pending: String? = null
    /** Page de lecture affichée : [url] reste celle de l'article. */
    var reader = false
    /** Canal vers le script du mode lecture de la page en cours. */
    var readerPort: WebExtension.Port? = null
    /** Autorisations du site en cours (dont l'exception au blocage du pistage). */
    var permissions: List<ContentPermission> = emptyList()

    /** Nouvel onglet : la page d'accueil de l'app s'affiche à la place du site. */
    val isHome get() = url.isEmpty() || url == "about:blank"
}
