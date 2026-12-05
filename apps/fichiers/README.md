# Fichiers

Gestionnaire de fichiers. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce et aucun accès réseau.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:fichiers:assembleRelease
adb install -r apps/fichiers/build/outputs/apk/release/fichiers-release.apk
./gradlew :apps:fichiers:testDebugUnitTest      # types, noms libres, tri naturel, recherche, formats, corbeille, doublons
```

## Fonctions

- **Accueil** : chaque stockage (mémoire interne, carte SD, clé USB) avec sa place libre ; les catégories Images, Vidéos, Audio, Documents, Téléchargements et Applications (.apk), avec leur nombre et leur taille ; « Faire de la place » et la Corbeille.
- **Parcourir** : les dossiers, avec le chemin en haut (chaque morceau y ramène ; le premier change de stockage). Liste avec miniatures ou grille, tri par nom (ordre naturel : « img2 » avant « img10 »), date, taille ou type, dossiers en premier. Les fichiers cachés (commençant par un point) ne sont pas montrés.
- **Récents** : les fichiers modifiés ces 30 derniers jours.
- **Ouvrir** : toucher un fichier l'ouvre dans l'app adaptée (Galerie, Musique, Lecteur, Agenda…), Android proposant le choix s'il y en a plusieurs. Un .apk s'installe, avec la confirmation d'Android.
- **Sélection** (appui long) : copier ou déplacer (puis ouvrir le dossier de destination et « Coller ici »), partager, mettre à la corbeille, renommer, ouvrir avec, afficher dans le dossier, propriétés (taille d'un dossier comprise). Un nom déjà pris : garder les deux, remplacer ou ignorer.
- **Corbeille** : 30 jours, puis suppression ; « Annuler » juste après. Chaque stockage a son dossier caché `.Corbeille` (un simple renommage, instantané même pour un gros dossier), ignoré par Galerie et Musique.
- **Recherche** par nom, sans accents ni casse : dans tout le stockage, ou dans le dossier ouvert.
- **Faire de la place** : plus gros fichiers, plus gros dossiers et doublons (même taille et même contenu au début et à la fin), chacun s'ouvre ou va à la corbeille.
- **Choisir un fichier pour une autre app** : quand une app demande un fichier (pièce jointe, import…), Fichiers est proposé ; seuls les types demandés sont montrés, plusieurs fichiers si l'app l'accepte.
- Galerie, Musique et les autres apps sont prévenues des fichiers copiés, déplacés ou supprimés.

## Limites

- Carte SD et clé USB : lecture partout ; avant Android 11, Android n'autorise l'écriture sur ces stockages qu'en passant par son propre sélecteur. Copier ou supprimer y échoue alors avec un message.
- Une opération longue (copie de gros dossiers) se poursuit tant que l'app reste ouverte.

## Autorisations

- `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE` (Android 6 à 10), `MANAGE_EXTERNAL_STORAGE` (« Accès à tous les fichiers », Android 11 et plus) : lire et ranger les fichiers.
- `REQUEST_INSTALL_PACKAGES` : installer un .apk touché.

## Organisation

- `data/Model.kt` : Kotlin pur et testé (types, noms libres, validité, recherche sans accents, tri naturel, formats, corbeille, doublons).
- `fs/Fs.kt` (stockages, dossiers, MediaStore prévenu), `fs/Ops.kt` (copier, déplacer, renommer), `fs/Trash.kt` (corbeille), `fs/Index.kt` (catégories et récents par le MediaStore, recherche et analyse).
- `ui/` : `MainActivity` (3 onglets, sélection, choix de fichier ; `PickHost` pour les autres apps), `TrashActivity`, `AnalyzeActivity`, `FileAdapter`, `Thumbs`, `Opener`.
