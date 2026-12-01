# Musique : lecteur MP3 hors-ligne

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23). Usage personnel, aucune permission Internet.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:musicplayer:assembleRelease            # un seul APK (~3 Mo), sans code natif
adb install -r apps/musicplayer/build/outputs/apk/release/musicplayer-release.apk
./gradlew :apps:musicplayer:testDebugUnitTest          # tags ID3, chemins SAF, ordre aléatoire, noms de fichiers
```

Le build release est signé avec la clé debug, ce qui permet de l'installer directement.

## Onglets

- **Bibliothèque** : Titres (tri par titre, artiste, album, ajout récent, durée), Albums (grille), Artistes, Dossiers. L'icône ⚙ ouvre les réglages.
- **Playlists** :
  - deux listes automatiques, « Titres likés » et « Récemment écoutés » ;
  - tes playlists, qu'on crée, renomme et supprime. On réordonne les titres avec la poignée ≡ et on en retire un en le glissant vers la gauche.
- **Recherche** : instantanée et insensible aux accents. Elle porte sur les titres, artistes et albums.

Un mini-lecteur apparaît au-dessus des onglets. On le glisse vers la gauche pour passer au titre suivant, vers la droite pour revenir au précédent. Le toucher ouvre le lecteur plein écran ; on le referme en le tirant vers le bas. Il propose :
- pochette, j'aime, barre de progression ;
- aléatoire, répétition (tout / un titre) ;
- **minuteur de sommeil** : durée ou « fin du titre », avec fondu sur les 15 dernières secondes ;
- **égaliseur** : préréglages du système, bandes manuelles, renfort des basses ;
- **file d'attente** : glisser pour réordonner, balayer pour retirer, « Vider ».

Dans les listes, le titre en cours porte un indicateur animé (barres d'égaliseur), figé en pause.

**Actions rapides** : glisser un titre vers la droite le met en « Lire ensuite », vers la gauche l'ajoute à la fin de la file. Dans une playlist, glisser vers la gauche retire le titre.

Le menu ⋮ d'un titre propose : J'aime, Lire ensuite, Ajouter à la file, Ajouter à une playlist, Voir l'album ou l'artiste, Modifier les infos.

**Sélection multiple** (titres, albums, dossiers, playlists, recherche) : un appui long sélectionne un titre, puis chaque toucher en ajoute ou en retire un. Une barre remplace alors le mini-lecteur :
- « Tout » sélectionne toute la liste ;
- Lire ensuite, Ajouter à la file, Ajouter à une playlist, J'aime (ou retirer des likés), Modifier les infos ;
- ✕ ou le bouton retour annule la sélection.

## Édition des tags

Les modifications sont **écrites dans le fichier MP3** (ID3v2), si bien qu'on les retrouve sur PC et dans les autres lecteurs.
- Champs : titre, artiste, album, artiste de l'album, n° de piste, année, genre.
- Pochette : on choisit une image dans la galerie. Elle est recadrée en carré 600 × 600 px (JPEG), puis on peut la retirer.
- Bouton ✎ d'un album ou d'un dossier : modifie tous ses titres d'un coup. Un champ aux valeurs différentes reste vide et n'est changé que si on y tape quelque chose.
- « Remplir depuis le nom du fichier » (sur un titre), ou interrupteur « depuis le nom de chaque fichier » (sur un album ou un dossier) : `Artiste - Titre.mp3` donne l'artiste et le titre. Un numéro de piste en tête (`03 - …`) est aussi repris.

**Carte SD :** Android 6 n'autorise pas l'écriture directe sur la carte SD. À la première modification, l'app explique la marche à suivre puis ouvre le sélecteur du système :
1. Choisis la **racine de la carte SD**.
2. Touche « Sélectionner ».
3. Si la carte n'apparaît pas, ouvre le menu ⋮ et active « Afficher la carte SD ».

L'autorisation est mémorisée. On la gère dans Réglages › Modification des fichiers.

**Sécurité de l'écriture** (`tags/Mp3TagFile.kt`) :
- **Si le nouveau tag tient dans l'ancien**, remplissage compris : seul l'en-tête du fichier est réécrit. L'audio ne bouge pas.
- **Sinon** :
  1. Le fichier est copié dans le cache.
  2. Il est réécrit : nouveau tag avec 2 Ko de marge, puis l'audio.
  3. En cas d'erreur, l'original est restauré depuis la copie. La copie n'est supprimée qu'en cas de succès.

Les trames inconnues sont conservées, et un tag 2.3 ou 2.4 garde sa version. ID3v1 est mis à jour s'il existe. Ce code ne dépend d'aucune bibliothèque. jaudiotagger 3.x utilise `java.nio.file`, absent d'Android 6.

## Lecture

- **Media3 / ExoPlayer** dans un `MediaSessionService` (`player/PlaybackService.kt`) gère la notification, l'écran verrouillé, les boutons du casque et du Bluetooth, et la pause quand le casque est débranché.
- **Enchaînement sans blanc** : natif dans ExoPlayer pour les MP3 avec en-tête LAME/Xing.
- **Fondu enchaîné** (0 à 12 s, Réglages), dans `player/Crossfader.kt` :
  - un second lecteur reprend la fin du titre pendant que le lecteur principal passe au suivant et monte en volume ;
  - la session et la notification ne voient qu'un lecteur ;
  - les titres trop courts (moins de 2 × la durée du fondu + 10 s) enchaînent sans fondu.
- **Aléatoire à la Spotify** (`player/QueueShuffleOrder.kt`) :
  - le titre en cours passe en tête du mélange ;
  - « Lire ensuite » est joué juste après lui, même en aléatoire.
- **Normalisation** : utilise les tags ReplayGain (`REPLAYGAIN_TRACK_GAIN`, sinon `ALBUM_GAIN`), à calculer sur PC avec MP3Gain ou foobar2000. Les titres sans tag gardent leur volume.
- **Reprise** : la file d'attente, la position, l'aléatoire et la répétition sont restaurés au redémarrage (`player/QueueStore.kt`).

## Sauvegarde

Réglages › Sauvegarde :
- **Exporter** écrit les likés et les playlists dans un fichier JSON, à l'endroit choisi (par exemple sur la carte SD).
- **Importer** fusionne un fichier exporté. Les likés s'ajoutent aux existants. Une playlist de même nom est remplacée, les autres sont créées.

À l'import, chaque titre est retrouvé par son chemin exact, sinon par son chemin relatif au stockage (carte SD ↔ mémoire interne), sinon par son nom de fichier s'il est unique. On peut ainsi copier ses playlists d'un téléphone à l'autre. Avant d'importer, l'app indique combien de titres sont introuvables (`data/Backup.kt`).

## Données

| Donnée | Où |
|---|---|
| Liste des titres | MediaStore (indexe la mémoire interne et la carte SD), relu à chaque retour dans l'app |
| Likés, playlists, historique | SQLite `musique.db` ; les titres sont identifiés par leur chemin |
| Pochettes affichées | lues dans le tag du fichier, réduites, cache mémoire LRU (`ui/common/ArtLoader.kt`) |
| Réglages | SharedPreferences |

**Limites :**
- Déplacer ou renommer un fichier le fait sortir des playlists et des likés, car l'identifiant est le chemin. Exporter puis réimporter une sauvegarde les retrouve si le nom de fichier n'a pas changé.
- Pas de paroles, de widget ni de statistiques d'écoute pour l'instant.
