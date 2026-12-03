# Galerie

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23), sans bibliothèque tierce : vignettes, zoom et recadrage sont faits maison.

Elle montre les photos et vidéos du téléphone, lues dans le MediaStore d'Android. Rien ne quitte le téléphone : l'app n'a pas la permission Internet.

Permissions :
- photos et vidéos, en lecture (Android 13+ : par type ; avant : stockage partagé) ;
- avant Android 11 : écriture dans le stockage partagé, pour la corbeille et les copies retouchées.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:galerie:assembleRelease
adb install -r apps/galerie/build/outputs/apk/release/galerie-release.apk
./gradlew :apps:galerie:testDebugUnitTest      # jours, albums, corbeille, recadrage
```

## Onglets

- **Photos** : toutes les photos et vidéos, de la plus récente à la plus ancienne, par jour (« Aujourd'hui », « Hier », « Lundi 30 novembre »…). Poignée de défilement rapide à droite.
- **Albums** : les dossiers du téléphone. Appareil photo et Captures d'écran en tête, puis les autres du plus récent au plus ancien. Toucher un album ouvre sa grille.
- **Appui long** sur une vignette : sélection multiple ; partager, mettre à la corbeille, tout sélectionner.
- Menu ⋮ : Corbeille, Réglages (nombre de photos par ligne, accès aux photos).

Le thème et la couleur sont ceux de la suite, réglés dans l'app Réglages.

## Visionneuse

- Glisser pour passer d'une photo à l'autre, pincer ou toucher deux fois pour zoomer, toucher une fois pour masquer les barres.
- Partager, Retoucher, Mettre à la corbeille ; menu ⋮ : « Utiliser comme… » (fond d'écran, photo de contact…).
- Vidéos : le bouton ▶ les lit avec le lecteur d'Android (`ui/VideoActivity.kt`).

## Retouche

Rotation par quarts de tour et recadrage, libre ou au format carré, 4:3, 3:4, 16:9 ou 9:16. Le résultat est une **copie** JPEG (`IMG_1234_modifiee.jpg`), rangée à côté de l'original avec sa date et son appareil (EXIF) : elle apparaît juste à côté dans la grille. L'original n'est jamais modifié.

Avant Android 10, la copie va dans le dossier de l'original. À partir d'Android 10, elle va dans le même dossier s'il est dans DCIM ou Pictures, sinon dans Pictures/Galerie.

## Corbeille

- **Android 11 et plus** : corbeille du système. Android demande confirmation, puis supprime définitivement au bout de 30 jours.
- **Avant Android 11** : corbeille de l'app. Les fichiers sont déplacés dans `Android/data/fr.galerie/files/trash`, sur le même stockage, donc instantanément, même pour une longue vidéo. L'index est dans `files/trash.json`. Ils sont supprimés au bout de 30 jours, au lancement suivant de l'app. « Annuler » remet tout de suite une suppression en place. Désinstaller Galerie efface cette corbeille.
- Dans la corbeille : toucher pour choisir, puis Restaurer ou Supprimer ; « Vider » supprime tout.

## Depuis les autres apps

- **Ouvrir une image ou une vidéo** (Messages, navigateur, gestionnaire de fichiers) : visionneuse seule, avec partage et retouche.
- **Choisir une photo** (`GET_CONTENT`, `PICK`) : grille de choix avec sélection d'album ; plusieurs photos si l'app le demande.
- **Contacts** ouvre directement la Galerie pour la photo d'un contact quand elle est installée.
- L'aperçu de l'appareil photo (`com.android.camera.action.REVIEW`) s'ouvre aussi dans la visionneuse.

## Limites

- Les GIF animés s'affichent en image fixe.
- Android 14+ : si l'accès est limité à quelques photos, la Galerie ne montre que celles-là ; il faut autoriser toutes les photos dans les réglages d'Android.
- Avant Android 11, la corbeille suppose l'autorisation d'écrire. Sans elle, la mise à la corbeille échoue avec un message.

## Organisation

- `data/Model.kt` : `Media`, `Album`, et `Grouping` (jours, albums, libellés), en Kotlin pur et testé.
- `data/MediaRepo.kt` : lecture du MediaStore.
- `data/Trash.kt` : les deux corbeilles, avec `TrashIndex` testé.
- `data/Editor.kt`, `data/Bitmaps.kt` : décodage à la bonne taille, rotation EXIF, copie retouchée.
- `ui/Thumbs.kt` : vignettes en cache, chargées en tâche de fond, les plus récemment demandées d'abord.
- `ui/GridAdapter.kt`, `ui/GridFragment.kt`, `ui/AlbumsFragment.kt` : grilles et sélection.
- `ui/ViewerActivity.kt`, `ui/ZoomImageView.kt`, `ui/EditActivity.kt`, `ui/CropView.kt`, `ui/PickActivity.kt`, `ui/TrashActivity.kt`.
