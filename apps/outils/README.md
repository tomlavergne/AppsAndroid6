# Outils

Boussole, niveau, loupe, sonomètre, règle et rapporteur. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce et aucun accès réseau.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:outils:assembleRelease
adb install -r apps/outils/build/outputs/apk/release/outils-release.apk
./gradlew :apps:outils:testDebugUnitTest      # angles, points cardinaux, inclinaisons, règle, zoom, niveaux sonores
```

## Fonctions

L'accueil est une grille de tuiles ; l'appui long sur l'icône ouvre directement la boussole, le niveau ou la loupe.

- **Boussole** : cap en degrés et point cardinal. Nord magnétique, ou nord vrai si une position est connue (dernière position du téléphone, jamais de recherche GPS). Fonctionne aussi téléphone debout. Signale quand il faut étalonner (geste en 8).
- **Niveau** : à plat, deux axes ; debout sur un bord, un axe. Étalonnage sur une surface de référence.
- **Loupe** : caméra arrière avec zoom, lampe et image figée.
- **Sonomètre** : niveau sonore approché en dB, historique, minimum, moyenne et maximum, étalonnage. Le son n'est jamais enregistré.
- **Règle** : centimètres et pouces, deux traits mobiles ; étalonnage avec une carte bancaire (85,60 mm).
- **Rapporteur** : posé (le téléphone sur la tranche ou à plat sur une pente, avec « Figer »), à l'écran (deux branches au doigt), ou sur l'image de la caméra.

## Autorisations

Toutes facultatives, demandées seulement à l'ouverture de l'outil qui en a besoin :

- `CAMERA` : loupe et rapporteur sur l'image. Rien n'est photographié.
- `RECORD_AUDIO` : sonomètre. Rien n'est enregistré.
- `ACCESS_COARSE_LOCATION` : nord vrai de la boussole.

## Organisation

- `data/Maths.kt` : Kotlin pur et testé (angles, cap, inclinaisons, règle, zoom, niveaux sonores).
- `cam/CameraPreview.kt` : aperçu Camera2, zoom, lampe, image figée.
- `ui/` : `HomeActivity` (tuiles), `ToolActivity` (écran commun), une activité par outil, `Views.kt` (cadran, bulle, sonomètre, règle, rapporteur).
