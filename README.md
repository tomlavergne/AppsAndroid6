# AndroidSuite

Apps Android à usage personnel, réunies dans un seul dépôt. Elles partagent la même stack :
- Kotlin, vues XML avec viewBinding, Material 3 ;
- Android 6 minimum (API 23) ;
- textes en français uniquement ;
- build release signé avec la clé de production de la suite (`~/.android-suite/`, hors du dépôt), installé et mis à jour par le Store.

| App | Dossier | Rôle |
|---|---|---|
| Épure | [apps/launcher](apps/launcher) | Launcher sombre et léger |
| Prévisions | [apps/previ](apps/previ) | Météo marine (kite, wing, windsurf, surf) |
| Musique | [apps/musicplayer](apps/musicplayer) | Lecteur MP3 hors-ligne |
| Lecture | [apps/reader](apps/reader) | Lecteur EPUB hors-ligne |
| Séances | [apps/seances](apps/seances) | Carnet de musculation (programmes, minuteur de repos, records) |
| Messages | [apps/messages](apps/messages) | App SMS et MMS par défaut (double SIM, envois programmés) |
| Téléphone | [apps/phone](apps/phone) | App d'appel par défaut (journal, contacts, filtrage, double appel) |
| Contacts | [apps/contacts](apps/contacts) | Carnet d'adresses (groupes, doublons, anniversaires, vCard) |
| Calcul | [apps/calcul](apps/calcul) | Calculatrice (résultat en direct, %, mémoire, scientifique, historique) et convertisseur d'unités |
| Horloge | [apps/horloge](apps/horloge) | Réveils (sonnerie au choix, rappel, jours), horloges du monde, minuteur et chrono avec tours |
| Navigateur | [apps/navigateur](apps/navigateur) | Navigateur web sur le moteur de Firefox (onglets, navigation privée, favoris, bloqueur de pubs, téléchargements, mode lecture) |
| Notes | [apps/notes](apps/notes) | Notes et listes à cocher (épinglées, colorées, recherche, archives, corbeille, export) |
| Tâches | [apps/taches](apps/taches) | Tâches du jour, listes, échéances, rappels (« Fait », « Plus tard ») et répétitions |
| Agenda | [apps/agenda](apps/agenda) | Mois, Semaine et Planning sur le calendrier d'Android, rappels, abonnements iCal, fériés, anniversaires et tâches |
| Dictaphone | [apps/dictaphone](apps/dictaphone) | Enregistrements avec pause, écran éteint, pause pendant les appels, écoute à vitesse réglable, coupe, corbeille |
| Fichiers | [apps/fichiers](apps/fichiers) | Gestionnaire de fichiers : catégories, dossiers, récents, copier/déplacer, corbeille, recherche, faire de la place, carte SD, choix de fichiers |
| Lampe | [apps/lampe](apps/lampe) | Lampe torche allumée dès l'ouverture, intensité, stroboscope, SOS, tuile, écran blanc |
| Outils | [apps/outils](apps/outils) | Boussole, niveau, loupe, sonomètre, règle et rapporteur |
| Habitudes | [apps/habitudes](apps/habitudes) | Habitudes oui/non, quantité ou à éviter, fréquences souples, séries, calendrier, rappels et bilan du soir |
| Photo | [apps/photo](apps/photo) | Appareil photo : photo, vidéo et lecture de QR codes, flash, minuteur, zoom, mise au point, exposition, formats ; répond aux autres apps |
| Mail | [apps/mail](apps/mail) | Messagerie IMAP/SMTP multicompte (Gmail et Outlook en OAuth) : fils, dossiers, pièces jointes, recherche, hors ligne, brouillons, annulation de l'envoi, envoi programmé, images distantes bloquées |
| Carte | [apps/carte](apps/carte) | Carte OpenStreetMap, position, recherche d'adresses, lieux, itinéraires, trajets GPX, zones hors ligne |
| Authentificateur | [apps/auth](apps/auth) | Codes de double authentification (TOTP, Steam), coffre chiffré, sauvegarde, import, transfert |
| Galerie | [apps/galerie](apps/galerie) | Photos et vidéos par jour et par album (corbeille, partage, rotation, recadrage) |
| Réglages | [apps/reglages](apps/reglages) | Thème et couleur de toute la suite, apps par défaut, notifications ; entrée dans les Paramètres d'Android une fois intégré |
| Store | [apps/store](apps/store) | Installe et met à jour les apps de la suite (publication : `tools/store.py`) |

Chaque app a son propre README : fonctions, données, limites.

## Organisation

```
AndroidSuite/
├─ gradle/libs.versions.toml   versions communes (AGP, Kotlin, Material, Media3…)
├─ build-logic/                plugins Gradle maison : configuration commune à toutes les apps
├─ core/ui/                    thème partagé : clair/sombre, barres système, couleurs d'accent,
│                              thème commun choisi dans Réglages (SuiteTheme)
├─ core/crash/                 rapports de plantage (ajouté d'office à chaque app)
├─ tools/store.py              publication dans le Store (voir apps/store/README.md)
└─ apps/                       une app par dossier (un module Gradle chacune)
```

**Configuration commune** (`build-logic/convention/src/main/kotlin/Conventions.kt`). Le plugin `suite.android.application` applique :
- compileSdk et targetSdk 36, minSdk 23, Java 17 ;
- viewBinding et BuildConfig ;
- en release : R8, réduction des ressources et signature avec la clé de production (la build échoue sans elle) ;
- versionCode = nombre de commits, versionName suivi du hash du commit ;
- le module `core/crash`.
- ressources limitées au français.

Le `build.gradle.kts` d'une app ne déclare donc plus que son identifiant, sa version, ses dépendances et ses particularités, par exemple les APK par processeur de Previ. Les modules partagés utilisent `suite.android.library`.

**Thème partagé** (`core/ui`) :
- `Theme.Suite` relie les couleurs Material 3 à une palette nommée (`@color/bg`, `@color/surface`, `@color/primary`…). Il règle aussi la barre de navigation : sombre avant Android 8.1, dont les boutons restent clairs, puis assortie à l'app.
- Une app en hérite, puis redéfinit la palette dans ses propres `colors.xml` si elle veut ses couleurs. Previ le fait, MusicPlayer garde la palette par défaut.
- `Theme` / `ThemeMode` : réglage Sombre / Clair / Système.
- `Accent` : couleurs d'accent au choix. Elles s'appliquent par `theme.applyStyle(...)` avant `super.onCreate()`.

Le Launcher a un thème à part (fond d'écran visible, barres transparentes) : il n'utilise que la configuration commune.

## Compiler

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew assembleRelease testDebugUnitTest lintDebug     # toutes les apps
./gradlew :apps:musicplayer:assembleRelease               # une seule app
adb install -r apps/musicplayer/build/outputs/apk/release/musicplayer-release.apk
```

`local.properties` (chemin du SDK Android) n'est pas versionné : le copier depuis un ancien projet ou le laisser à Android Studio.

## Ajouter une app

1. Créer `apps/monapp/` avec `build.gradle.kts` :
   ```kotlin
   plugins { alias(libs.plugins.suite.application) }
   android {
       namespace = "fr.monapp"
       defaultConfig { applicationId = "fr.monapp"; versionName = "1.0" }  // versionCode automatique
   }
   dependencies {
       implementation(project(":core:ui"))   // thème partagé
       implementation(libs.material)
   }
   ```
2. Ajouter `include(":apps:monapp")` dans `settings.gradle.kts`.
3. Dans le manifeste, utiliser un thème qui hérite de `Theme.Suite`.
4. Pour la publier dans le Store : ajouter `apps/monapp/store.properties` (package, name, summary, description).

**Règle de partage :** du code ne passe dans un module `core/…` que lorsqu'au moins deux apps s'en servent. Avant, il reste dans l'app.

## Historique

Les trois apps viennent de dépôts séparés : Launcher, Previ et MusicPlayer sur GitHub. Elles ont été importées avec leur historique (`git subtree`). `git log --graph` montre la fusion de chacune.
