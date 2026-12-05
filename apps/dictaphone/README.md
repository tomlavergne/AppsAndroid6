# Dictaphone

Enregistrer sa voix, écouter, couper. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce et aucun accès réseau : les enregistrements restent dans le dossier privé de l'app.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:dictaphone:assembleRelease
adb install -r apps/dictaphone/build/outputs/apk/release/dictaphone-release.apk
./gradlew :apps:dictaphone:testDebugUnitTest      # durées, dates, forme d'onde, en-têtes AAC, corbeille, coupe
```

## Fonctions

- **Enregistrer** : le bouton rouge. La durée et la forme d'onde s'affichent pendant l'enregistrement ; **Pause** et reprise sans créer de second fichier. L'enregistrement continue écran éteint ou dans une autre app, avec une notification (Pause / Reprendre, Arrêter).
- **Appels** : un appel met l'enregistrement en pause (l'appel lui-même n'est jamais enregistré) ; on reprend ensuite d'un geste.
- **Sûreté** : le son est écrit au fil de l'eau ; si l'app est arrêtée en plein enregistrement, il est récupéré au lancement suivant. L'enregistrement s'arrête de lui-même si le stockage est presque plein.
- **Liste** : nom, date, taille, durée. Menu d'une ligne : renommer, partager, exporter (vers un dossier choisi), supprimer (avec « Annuler »).
- **Écoute** : forme d'onde (toucher ou glisser pour se déplacer), ±10 secondes, vitesse 0,75× à 2× (gardée d'une écoute à l'autre). Pause si le casque est débranché ou si une autre app prend le son.
- **Couper** : deux poignées sur la forme d'onde délimitent la partie gardée ; on l'écoute, puis « Copie » (l'original reste) ou « Remplacer ». Sans réencodage, donc sans perte.
- **Corbeille** : 30 jours, puis suppression ; restaurer, supprimer pour de bon, vider.

## Format

AAC-LC, 44,1 kHz, mono, 96 kbit/s, dans un fichier `.m4a` (environ 43 Mo par heure). MediaRecorder ne sait mettre en pause qu'à partir d'Android 7 : l'app encode elle-même le son du micro (AudioRecord et MediaCodec). Pendant l'enregistrement, le son est écrit en AAC brut (ADTS), lisible même coupé net, puis mis en boîte `.m4a` à l'arrêt.

## Autorisations

- `RECORD_AUDIO` : le micro (demandée au premier enregistrement).
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `WAKE_LOCK` : enregistrer écran éteint.
- `POST_NOTIFICATIONS` : la notification de l'enregistrement en cours (Android 13 et plus).

## Organisation

- `data/Rec.kt` : Kotlin pur et testé (durées, tailles, dates, noms de fichier, forme d'onde, en-têtes ADTS, corbeille, coupe).
- `data/Db.kt` : la liste (SQLite) et les fichiers. `rec/Encoder.kt` : micro → AAC. `rec/Media.kt` : mise en boîte, récupération, coupe. `rec/RecorderService.kt` : enregistrement au premier plan, appels.
- `ui/` : `MainActivity` (liste et bouton rouge), `PlayerActivity` (écoute et coupe), `TrashActivity`, `WaveView`.
