# Épure — launcher sombre et léger

Écran d'accueil Android natif en Kotlin, avec des vues XML et les composants Material 3. Pas de barre de recherche Google, pas de réseau, aucune permission sensible. Il tourne à partir d'Android 6 (API 23) et vise le Crosscall Trekker-M1 Core (480 × 854). Usage personnel.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:launcher:assembleRelease            # APK unique, ~1,7 Mo
adb install -r apps/launcher/build/outputs/apk/release/launcher-release.apk
./gradlew :apps:launcher:testDebugUnitTest          # placement, échanges, dossiers, pages, colonnes, sérialisation
```

Le build release est signé avec la clé de production de la suite, comme les autres apps : il s'installe et se met à jour par le Store. Après l'installation, appuyer sur le bouton Accueil, choisir « Épure » puis « Toujours ».

Pour revenir au launcher d'origine : Paramètres → Applications → Épure → « Effacer les valeurs par défaut », ou désinstaller Épure.

## Accueil

- **Grille** : 2, 3, 4 ou 5 colonnes (4 par défaut), de la barre d'état jusqu'en bas de l'écran. Le nombre de rangées s'adapte à la hauteur de l'écran (5 sur le Trekker-M1 Core). Chaque app a sa case, et des cases peuvent rester vides. Il n'y a ni horloge ni date : la barre d'état affiche déjà l'heure et la batterie.
- **Pas de tiroir ni de dock** : toutes les apps sont sur l'accueil (ou dans un dossier). Une app installée se pose d'elle-même dans la première case libre ; une app désinstallée, masquée par l'administrateur ou désactivée libère sa case. Au premier lancement, les apps par défaut (téléphone, SMS, appareil photo, navigateur) prennent les premières cases, puis les autres suivent par ordre alphabétique.
- **Pages** : quand les cases d'un écran ne suffisent plus, une page s'ajoute. On passe de l'une à l'autre en glissant à gauche ou à droite ; des points en bas indiquent la page. Une page devenue vide disparaît. Accueil ou Retour ramènent à la première page.
- **Masquer** une app (menu de l'appui long, ou en la lâchant sur « Masquer ») la retire de l'accueil ; elle revient avec « Apps masquées » dans le menu du fond.
- **Fond** (appui long sur le fond → « Fond… ») : le fond d'écran Android sous un voile sombre (`res/values/colors.xml` → `veil`), ou une couleur unie parmi 9 teintes sombres (liste `BACKGROUNDS` dans `ui/AppMenu.kt`), dont le **noir absolu** (#000000, pixels éteints sur un écran AMOLED). Avec une couleur unie, le fond d'écran Android n'est plus du tout dessiné, ce qui économise de la mémoire.

## Gestes

| Geste | Action |
|---|---|
| Glisser à gauche ou à droite | Page suivante ou précédente |
| Glisser vers le bas | Volet des notifications (il descend dès que le doigt a parcouru ~1 cm, sans attendre qu'on le lève) |
| Appui long sur une app, puis glisser | Déplace l'app (voir ci-dessous) |
| Appui long sur une app, relâcher sans bouger | Menu : sortir du dossier, renommer, masquer, infos, désinstaller |
| Appui long sur le fond (le menu s'ouvre au lever du doigt) | Fond (fond d'écran ou couleur), apps masquées, colonnes (2 à 5), grandes icônes, noms sous les icônes, Réglages |

## Réglages d'affichage

Ils sont dans le menu de l'appui long sur le fond :
- **Colonnes** : 2, 3, 4 ou 5. Moins il y a de colonnes, plus les icônes et les noms sont grands : 72 dp en 2 colonnes, 60 dp en 3, 48 dp en 4 ou 5. Chaque app garde sa rangée et sa colonne quand c'est possible ; les autres vont dans les premières cases libres, quitte à ouvrir une page.
- **Grandes icônes** (mode gants) : 12 dp de plus, sur l'accueil et dans les dossiers. Les cases sont plus grandes, donc il y a moins de rangées ; les icônes sont redessinées à la bonne taille pour rester nettes.
- **Noms sous les icônes** : décocher pour un accueil sans texte, avec des cases plus basses et donc plus de rangées. Les dossiers gardent toujours les noms.

Après un changement de taille, les cases se redistribuent sur les pages ; rien n'est perdu.

## Déplacer les apps

L'appui long soulève l'icône, qu'on peut alors faire glisser :
- **Sur l'accueil** : vers n'importe quelle case. Lâchée sur le bord d'une case occupée, les deux apps échangent leur place ; lâchée au centre d'une autre app, elle crée un dossier (voir ci-dessous).
- **Vers une autre page** : garder l'icône au bord gauche ou droit de l'écran ; la page change après un instant. Pendant le glisser, une page vide est proposée au bout.
- **Barre du haut** : « Masquer » retire l'app de l'accueil (voir « Apps masquées ») ; « Désinstaller » apparaît pour les apps non système.

Une app n'occupe qu'un emplacement à la fois. La logique est dans `data/LauncherState.kt` (`place`), le geste dans `ui/DragController.kt` (glisser-déposer natif d'Android) et la grille dans `ui/HomeGrid.kt`.

## Dossiers

- **Créer** : lâcher une app au centre d'une autre app de l'accueil. Un cercle autour de l'icône indique qu'on va créer un dossier ; ailleurs dans la case, les deux apps échangent leur place.
- **Ajouter** : lâcher une app n'importe où sur un dossier, depuis l'accueil ou un autre dossier.
- **Ouvrir** : toucher le dossier. Toucher le titre pour le renommer ; toucher à côté ou Retour pour fermer.
- **Sortir une app** : dans le dossier ouvert, appui long sur l'app puis glisser ; le dossier se ferme et on dépose l'app où on veut. Un dossier réduit à une seule app redevient cette app.
- **Menu du dossier** (appui long, relâcher sans bouger) : Renommer, Défaire le dossier (les apps reprennent sa case puis les premières cases libres).
- Un dossier se déplace sur l'accueil comme une app, d'une page à l'autre aussi.

## Points techniques

- Il n'y a qu'une seule activité (`HomeActivity`), ouverte en `singleTask` avec `stateNotNeeded` : si le système la tue, elle redémarre aussitôt.
- La liste des apps vient de `LauncherApps`. Elle est chargée hors du fil principal, puis rechargée seulement quand une app est installée, mise à jour ou supprimée.
- Les icônes sont rendues une seule fois en bitmap, à la taille affichée.
- WhatsApp, Paramètres et l'appareil photo ont une icône redessinée dans le style des autres apps (disque noir, motif blanc) : `res/drawable/icon_whatsapp.xml`, `icon_settings.xml` et `icon_camera.xml`. Pour en ajouter d'autres, compléter `ICON_OVERRIDES` dans `data/AppRepository.kt` (nom du paquet → icône).
- Les choix sont rangés dans `data/LauncherState.kt` (pur Kotlin, testé) et enregistrés dans les SharedPreferences (`data/Prefs.kt`). Quand une app est désinstallée, tout ce qui la concerne est effacé.
- Le volet des notifications s'ouvre avec `StatusBarManager.expandNotificationsPanel`, une API cachée appelée par réflexion. Elle demande la permission normale `EXPAND_STATUS_BAR`.
- Mesuré sur le Trekker-M1 Core : environ 29 Mo de mémoire (PSS).

## Thème de la suite

Le thème et la couleur de toutes les apps se règlent dans l'app **Réglages** (`apps/reglages`). Épure reste sombre mais prend la couleur choisie. Quand Réglages est installé, il remplace les Paramètres d'Android sur l'accueil (même icône), et l'entrée « Réglages » du menu d'appui long l'ouvre ; les Paramètres d'Android s'ouvrent depuis Réglages.
