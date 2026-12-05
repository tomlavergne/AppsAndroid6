# Lampe

Lampe torche. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce et aucun accès réseau.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:lampe:assembleRelease
adb install -r apps/lampe/build/outputs/apk/release/lampe-release.apk
./gradlew :apps:lampe:testDebugUnitTest      # morse, SOS, stroboscope
```

## Fonctions

- **Allumée tout de suite** : ouvrir l'app allume la lampe ; le gros bouton l'éteint ou la rallume.
- **Modes** : fixe, stroboscope (1 à 10 éclairs par seconde) et SOS en morse.
- **Intensité** : curseur sur les téléphones qui le permettent (Android 13 et plus, selon le flash).
- **Hors de l'app** : la lampe reste allumée, avec une notification « Éteindre ». Elle s'éteint si une autre app prend le flash.
- **Tuile** des réglages rapides (Android 7 et plus) et **raccourcis** par appui long sur l'icône : « Allumer ou éteindre » sans rien afficher, « Écran blanc ».
- **Écran blanc** : plein écran à luminosité maximale ; toucher passe au blanc chaud puis au rouge (qui préserve la vision de nuit).

## Autorisations

- Aucune pour le flash : il s'allume sans la permission caméra (`CameraManager.setTorchMode`).
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` : garder la lampe allumée hors de l'app.
- `POST_NOTIFICATIONS` : la notification « Éteindre » (Android 13 et plus).
- `CAMERA`, `FOREGROUND_SERVICE_CAMERA` (facultatives) : stroboscope et SOS rapides. Sur certains téléphones (Android 6 notamment), chaque allumage par `setTorchMode` rouvre la caméra (~0,5 s) : le flash plafonne alors à 2 ou 3 éclairs par seconde. L'app le dit et propose « Plus rapide avec la caméra » ; elle la garde alors ouverte pendant le clignotement et bascule le flash image par image, sans prendre d'image.

## Organisation

- `data/Signal.kt` : Kotlin pur et testé (morse, SOS, stroboscope).
- `data/Torch.kt` : le flash. `data/CamFlash.kt` : le flash rapide par la caméra. `data/LightService.kt` : l'état de la lampe, le clignotement et la notification.
- `ui/` : `MainActivity`, `ScreenActivity` (écran blanc), `ToggleActivity` (raccourci), `LampTile` (tuile).
