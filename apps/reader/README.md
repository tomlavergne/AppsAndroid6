# Lecture : lecteur EPUB hors-ligne

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23). Usage personnel, aucune permission Internet, APK release d'environ 2,3 Mo.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:reader:assembleRelease
adb install -r apps/reader/build/outputs/apk/release/reader-release.apk
./gradlew :apps:reader:testDebugUnitTest      # ZIP, OPF, sommaires, texte, recherche, sauvegarde
```

## Onglets

- **Accueil** : carte « Reprendre » du livre en cours (couverture, chapitre, avancement, bouton Continuer), puis les autres livres commencés et les derniers ajoutés.
- **Bibliothèque** : vue **Livres** (détail ci-dessous) ou **Auteurs** ; un toucher sur un auteur affiche ses livres. Les co-auteurs sont joints par « & », un livre apparaît sous chacun d'eux.
- **Notes** : surlignages, notes et marque-pages de tous les livres, groupés par livre, avec une recherche et des filtres (Tout, Surlignages, Notes, Marque-pages). Un toucher ouvre le livre au passage, et Retour ramène à la page où l'on en était. Un appui long permet de supprimer.
- **Réglages**.

## Bibliothèque

- **Dossiers surveillés** : on en choisit un ou plusieurs (mémoire interne ou carte SD) avec le sélecteur du système. Leurs EPUB, sous-dossiers compris, apparaissent en grille, avec couverture, auteur et avancement. La liste est actualisée à chaque retour dans l'app.
- **Filtres** : Tous, En cours, À lire, Terminés. **Tri** : lus récemment, titre, auteur, ajout, avancement. **Recherche** sur le titre et l'auteur, sans tenir compte des accents.
- **Appui long** sur un livre : marquer comme lu ou non lu, informations, retirer de la liste. Les livres retirés se réaffichent depuis les réglages.
- **Ouvrir avec** : un EPUB ouvert depuis un gestionnaire de fichiers est lu directement et ajouté à la bibliothèque.
- Les livres protégés par DRM (Adobe) sont signalés : leur texte est chiffré et illisible.

**Carte SD :** si elle n'apparaît pas dans le sélecteur, ouvre son menu ⋮ et active « Afficher la carte SD ».

## Lecture

- **Pages** (par défaut) ou **défilement** continu dans le chapitre.
- Pour tourner les pages :
  - toucher le tiers gauche ou droit de l'écran, ou balayer ;
  - touches de volume (désactivables) ;
  - une **touche apprise** : dans Réglages › « Touche pour tourner les pages », on appuie sur la touche voulue, par exemple la touche programmable du Crosscall. Si Android ne transmet pas la touche aux applications, l'écran le dit.
- Toucher le **centre** affiche les barres :
  - en haut : sommaire, recherche, marque-page ;
  - en bas : curseur d'avancement dans le livre, chapitre précédent ou suivant, panneau **Affichage**.
- **Affichage** : thème (sombre, clair, système), pages ou défilement, taille du texte, interligne, marges, police (celle du livre, Literata, serif, sans serif, chasse fixe), texte justifié avec césure. La page reste la même après un changement.
- **Liens et notes de bas de page** : un toucher suit le lien. Le bouton « Revenir », ou la touche Retour, ramène là où l'on était.
- La position est enregistrée à chaque page et reprise à l'ouverture.

## Marque-pages, surlignages, notes, recherche

- **Marque-page** : icône en haut à droite. Elle est pleine quand la page en porte un.
- **Surligner** : appui long sur un mot, ajuster la sélection, puis « Surligner » ou « Note ». Toucher un passage surligné permet de changer sa couleur (jaune, vert, bleu, rose), d'écrire ou modifier sa note, de copier le passage ou de supprimer le surlignage. Un passage annoté est souligné en pointillés.
- **Sommaire / Marque-pages / Notes** : un écran à trois onglets. Un toucher y mène au passage, un appui long permet de supprimer.
- **Recherche** dans tout le livre, sans tenir compte des accents ni de la casse, avec extraits. Le résultat choisi est mis en évidence dans la page.

## Sauvegarde

Réglages › Sauvegarde : **Exporter** écrit positions, marque-pages, surlignages et notes dans un fichier JSON. **Importer** les fusionne :
- la position la plus récente l'emporte ;
- rien n'est supprimé.

À l'import, un livre est retrouvé par son identifiant, même s'il a été déplacé, renommé ou copié sur un autre téléphone, sinon par son titre et son auteur. Les notes d'un livre pas encore présent sont gardées et réapparaissent quand son fichier est trouvé.

## Fonctionnement

- **Aucune bibliothèque EPUB** :
  - `epub/ZipReader.kt` lit le ZIP par accès direct sur le descripteur SAF, sans copier le livre ;
  - `epub/Markup.kt` analyse de façon tolérante le XML et le XHTML (entités non déclarées, balises mal fermées) ;
  - `epub/Opf.kt` lit l'OPF, le sommaire NCX (EPUB 2) ou nav (EPUB 3) et la couverture.
- **Rendu** dans le WebView du système (`reader/`) :
  - chaque chapitre est servi depuis le ZIP sur une adresse factice, `https://livre.local/`. Toute autre adresse est refusée, et les scripts du livre sont retirés ;
  - `assets/lecture/reader.js` met le chapitre en pages avec des colonnes CSS, applique les réglages et gère les gestes, la sélection et les surlignages.
- **Repère des positions** : le chapitre, plus le décalage d'un caractère dans le texte du chapitre. Kotlin (`Markup.bodyText`) et reader.js comptent ce texte de la même façon. Une position, un surlignage ou un résultat de recherche survit donc aux changements de police et de taille.

## Données

| Donnée | Où |
|---|---|
| Livres, positions (avec le titre du chapitre en cours), marque-pages, surlignages et notes | SQLite `lecture.db` (`data/UserData.kt`, version 2). Un livre est identifié par son identifiant OPF + la taille du fichier |
| Fichiers déjà vus | table `file` : un fichier inchangé n'est pas relu au scan |
| Couvertures | réduites à 300 px dans `filesDir/covers/` |
| Réglages, dossiers surveillés | SharedPreferences |

## Limites

- EPUB seulement (ni PDF, ni CBZ), et pas de DRM.
- Les polices du livre obfusquées (méthode IDPF) ne sont pas décodées : la police par défaut les remplace.
- Sur un WebView très ancien (Android 6 jamais mis à jour, Chrome 44), une taille de texte différente de 100 % rend les liens difficiles à toucher. Mettre à jour « Android System WebView » corrige le problème.
- Pas de lecture à voix haute ni de dictionnaire pour l'instant.

Police **Literata** : SIL Open Font License 1.1 (`assets/lecture/fonts/OFL.txt`), réduite aux caractères latins.
