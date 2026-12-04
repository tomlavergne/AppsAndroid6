# Navigateur

Navigateur web de la suite. App Android native en Kotlin, avec des vues XML et Material 3. Elle affiche les pages avec **GeckoView**, le moteur de Firefox, intégré à l'app : elle ne dépend pas du WebView d'Android, qui n'est plus mis à jour sur les vieux téléphones.

## Deux versions

Depuis GeckoView 144, Mozilla exige Android 8. L'app existe donc en deux saveurs :

| Saveur | Android | GeckoView | versionCode |
|---|---|---|---|
| `legacy` | 6 et plus (API 23) | 143, la dernière version pour Android 6-7, figée | nombre de commits |
| `current` | 8 et plus (API 26) | 153, la version de `gradle/libs.versions.toml` | nombre de commits + 1 000 000 |

Chaque saveur est découpée par processeur (`armeabi-v7a`, `arm64-v8a`), ce qui donne quatre APK d'environ 90 Mo. Le Store installe la plus haute version que le téléphone accepte : `current` sur Android 8 et plus, `legacy` en dessous.

Les versions de GeckoView après 153 dépendent d'AndroidX Core 1.19, qui demande `compileSdk 37`. Pour monter `current` plus haut, il faut d'abord passer toute la suite à AGP et compileSdk 37.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:navigateur:assembleRelease
# Android 6-7, processeur 32 bits :
adb install -r apps/navigateur/build/outputs/apk/legacy/release/navigateur-legacy-armeabi-v7a-release.apk
./gradlew :apps:navigateur:testLegacyDebugUnitTest   # adresses, recherche, onglets, noms de fichiers, pages d'erreur
```

## Fonctions

- **Barre d'adresse en bas**, à portée de pouce. Un texte tapé devient une adresse (« exemple.fr » → `https://exemple.fr`) ou une recherche. Des suggestions sont tirées des favoris et de l'historique. La barre montre aussi le nombre d'onglets et le menu.
- **Page d'accueil** : les favoris en grille et les sites récents.
- **Onglets** : les onglets normaux sont retrouvés au lancement suivant. Les **onglets privés** ne gardent rien (ni historique, ni cookies) et ont une barre violette.
- **Favoris et historique** : recherche, renommage, suppression d'une page. L'historique se vide pour la dernière heure, aujourd'hui ou en entier.
- **Bloqueur** :
  - la protection renforcée de Firefox en mode strict (pisteurs, cryptomineurs, empreintes numériques, réseaux sociaux) ;
  - **uBlock Origin**, fourni avec l'app (`assets/ublock.xpi`, signé par Mozilla).

  Il se désactive dans les Réglages, ou pour un seul site depuis le menu (« Protection »).
- **Téléchargements** : ils vont dans le dossier Téléchargements, avec une notification de progression.
  - Avant Android 10, l'app demande l'accès au stockage. Si on le refuse, les fichiers restent dans le dossier de l'app.
  - L'écran Téléchargements ouvre, partage ou supprime les fichiers.
- **Autres fonctions** :
  - partage de la page ;
  - recherche dans la page ;
  - **mode lecture** : l'article seul, extrait par Readability.js ;
  - version ordinateur ;
  - images et liens par appui long.
- **Sites** : les fenêtres popup s'ouvrent dans un nouvel onglet, les vidéos passent en plein écran. Les liens `tel:`, `sms:`, `mailto:` et `intent:` ouvrent l'app concernée.
- **Réglages** :
  - moteur de recherche : DuckDuckGo par défaut, ou Qwant, Google, Ecosia, Startpage ;
  - bloqueur ;
  - cookies tiers ;
  - effacement des données ;
  - versions et licences.
- Le thème suit celui de la suite. Quand la suite est en sombre, les sites sont aussi demandés en sombre.

## Pour les autres apps

L'app répond aux liens `http` et `https` (`VIEW`), à la recherche web (`WEB_SEARCH`) et à la catégorie `APP_BROWSER`. Elle peut donc être choisie comme navigateur par défaut, depuis Réglages › Apps par défaut › Navigateur. Un onglet ouvert par une autre app se ferme avec Retour, qui ramène à cette app.

## Vie privée

- **Autorisations des sites** : position, caméra, micro et notifications sont toujours refusés.
- **Données** : l'app ne demande aucune donnée personnelle et n'envoie rien en dehors des pages visitées.
- **Safe Browsing** : la vérification des sites dangereux de Firefox reste active.

## Organisation

- **`data/`** : en Kotlin pur et testé, sauf `Db.kt` et `Prefs.kt`.
  - `Url.kt` : adresse ou recherche.
  - `Engines.kt` : moteurs de recherche.
  - `Tabs.kt` : sauvegarde des onglets.
  - `Files.kt` : noms de fichiers.
  - `Days.kt` : jours de l'historique.
  - `Errors.kt` : pages d'erreur.
  - `Reader.kt` : page du mode lecture.
  - `Db.kt` : favoris, historique et téléchargements, en SQLite.
  - `Prefs.kt` : réglages.
- **`browser/`**
  - `Browser.kt` : le moteur, les sessions (une par onglet), les délégués GeckoView, uBlock Origin et le mode lecture.
  - `Downloader.kt` : enregistrement des fichiers et notifications.
- **`ui/`** :
  - `BrowserActivity` : l'écran principal ;
  - `Prompts` : les boîtes de dialogue des sites ;
  - les écrans Onglets, Favoris/Historique, Téléchargements et Réglages.
- **`assets/`** :
  - `ublock.xpi` ;
  - `reader/` : extension intégrée, avec `Readability.js` et `reader.js`.

## Licences

- **GeckoView** : MPL 2.0.
- **uBlock Origin** : GPL 3, fourni comme composant séparé et non modifié.
- **Readability.js** : Apache 2.0.

Les liens vers leur code source sont dans Réglages › Licences.

## Limites

- La barre du bas reste affichée pendant le défilement.
- Les APK sont lourds, environ 90 Mo, parce que le moteur est inclus.
- La saveur `legacy` ne recevra plus de correctif de sécurité de Mozilla.
- Pas de synchronisation, ni de gestionnaire de mots de passe.
