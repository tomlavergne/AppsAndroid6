# Notes

Notes et listes à cocher. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune permission, aucune bibliothèque tierce : les notes restent sur le téléphone, dans une base SQLite.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:notes:assembleRelease
adb install -r apps/notes/build/outputs/apk/release/notes-release.apk
./gradlew :apps:notes:testDebugUnitTest      # listes, recherche, corbeille, export et import
```

## Fonctions

- **Liste des notes** : les épinglées d'abord, puis les autres, de la plus récemment modifiée à la plus ancienne. La recherche en haut ignore les majuscules et les accents (« ete » trouve « Été »).
- **+** écrit une note ; le bouton au-dessus commence une liste à cocher.
- **Éditeur** :
  - titre et texte, enregistrés au fil de la frappe (pas de bouton Enregistrer) ; une note laissée vide n'est pas gardée ;
  - le bouton texte ⇄ liste transforme les lignes en éléments à cocher, et inversement ;
  - dans une liste, Entrée ajoute un élément, Effacer dans un élément vide le retire, et les éléments cochés passent en bas, barrés ;
  - épingler, couleur (les 8 teintes de la suite, ou aucune ; elles suivent le mode clair ou sombre) ;
  - menu : archiver, partager, créer une tâche, ouvrir un lien de la note, supprimer.
- **Archives et corbeille** (menu ⋮ de la liste) : une note archivée sort de la liste mais reste consultable. La corbeille garde les notes 30 jours, puis les supprime ; on peut restaurer, supprimer définitivement ou vider. Après « Archiver » ou « Supprimer », « Annuler » reste proposé quelques secondes.
- **Exporter** : une sauvegarde JSON (à réimporter) ou un fichier texte à lire ailleurs, dans le dossier choisi. **Importer** reprend une sauvegarde ; les notes déjà présentes ne sont pas dupliquées.

## Avec les autres apps

- **Partager vers Notes** : un texte partagé depuis une autre app (Navigateur, Messages…) ouvre une nouvelle note préremplie, gardée dès qu'on la quitte.
- **Créer une tâche** : ouvre la fiche d'une nouvelle tâche dans l'app Tâches, avec la note entière ou un élément de la liste. L'entrée n'apparaît que si Tâches est installée. L'appel passe par l'action `fr.taches.action.ADD`, réservée aux apps signées avec la clé de la suite.
- **Raccourcis** (appui long sur l'icône, Android 7.1 et plus) : « Nouvelle note », « Nouvelle liste ».

## Organisation

- `data/NoteText.kt` : Kotlin pur et testé. Listes à cocher (une ligne « [ ] » ou « [x] » par élément), aperçu, recherche, liens, corbeille, export et import.
- `data/Db.kt` : la table `notes` en SQLite. `data/Prefs.kt` : thème de la suite.
- `ui/MainActivity` (liste, recherche, export et import), `ui/EditActivity` (éditeur), `ui/ShelfActivity` (archives et corbeille), `ui/ShareActivity` (relais sans écran du partage), `ui/NotesAdapter`, `ui/NoteColors`.

## Limites

- Texte simple : pas de mise en forme, d'images ni de dessins.
- Les liens ne se touchent pas dans le texte : ils s'ouvrent depuis le menu.
- Pas de synchronisation : la sauvegarde passe par l'export.
