# Photo

Appareil photo de la suite. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Bibliothèques : CameraX 1.6.2 (androidx ; la 1.7 demande Android 7) et ZXing (déjà utilisé par l'Authentificateur) pour les QR codes. Aucun accès réseau.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:photo:assembleRelease
adb install -r apps/photo/build/outputs/apk/release/photo-release.apk
./gradlew :apps:photo:testDebugUnitTest      # contenu des QR codes, noms de fichiers, formats
```

## Fonctions

- **Modes** : Photo, Vidéo, QR code.
- **Prise de vue** : flash auto / allumé / éteint (torche en vidéo), caméra avant ou arrière, zoom à deux doigts ou double appui, mise au point et mesure au toucher, correction d'exposition, minuteur 3 ou 10 s.
- **Formats** : 4:3, 16:9 ou carré (l'aperçu montre exactement le cadrage) ; vidéo 720p, 1080p ou la meilleure possible ; qualité photo maximale ou rapide.
- **Enregistrement** : dans DCIM/Camera, comme l'appareil d'origine. La vignette ouvre la dernière photo dans la Galerie de la suite.
- **Bouton de volume** : déclenche (réglable). Son du déclencheur réglable (imposé par la loi dans certains pays, Android 13+).
- **QR codes** : liens, Wi-Fi (se connecter, copier le mot de passe), téléphone, SMS, e-mail, lieu, contact (vCard, MECARD), texte ; copier, partager.
- **Autres apps** : répond aux demandes de photo ou de vidéo (`IMAGE_CAPTURE`, `VIDEO_CAPTURE`), avec un écran pour reprendre ou valider.
- **Position** : jamais enregistrée dans les photos.

## Autorisations

- `CAMERA` : obligatoire.
- `RECORD_AUDIO` : demandée à la première vidéo ; sans elle, les vidéos sont muettes.
- `WRITE_EXTERNAL_STORAGE` : Android 9 et moins seulement.
- `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` : se connecter au réseau d'un QR code Wi-Fi.

## Organisation

- `data/` : Kotlin pur et testé (`Qr.kt` lit le contenu des QR codes, `Fmt.kt` noms et affichages) ; `Prefs.kt`.
- `cam/` : `Media.kt` (où enregistrer, vignettes, ouvrir dans la Galerie), `QrScan.kt` (analyse des images).
- `ui/` : `MainActivity` (et `CaptureActivity` pour les autres apps), `Views.kt` (déclencheur, cadre), `QrSheet.kt`, `SettingsActivity`.
