# Séances : carnet de musculation hors-ligne

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23). Usage personnel, aucune permission Internet, APK release d'environ 2,2 Mo.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:seances:assembleRelease
adb install -r apps/seances/build/outputs/apk/release/seances-release.apk
./gradlew :apps:seances:testDebugUnitTest      # 1RM, records, régularité, sauvegarde, bibliothèque
```

## Onglets

- **Accueil** :
  - la séance en cours, à reprendre ;
  - les séances de la semaine et la série de semaines actives ;
  - les **programmes**, avec ▶ pour démarrer et un toucher pour modifier ;
  - « Séance libre » et « Nouveau programme » ;
  - les muscles travaillés depuis 7 jours.
- **Historique** : calendrier du mois, avec un disque sous les jours de séance (toucher un jour filtre la liste), puis la liste des séances (durée, séries, volume). Le détail d'une séance permet de la **refaire**, la **modifier** ou la **supprimer**.
- **Exercices** :
  - la bibliothèque préremplie : 114 exercices, dont 15 étirements, classés par muscle ;
  - une recherche mot à mot sans tenir compte des accents, et un filtre par type ;
  - l'ajout de tes propres exercices.

  La fiche d'un exercice donne ses records, une courbe de progression (1RM estimé, charge max, volume, répétitions ou durée max) et son historique. Un exercice déjà fait se masque au lieu d'être supprimé.
- **Réglages** :
  - thème et couleur d'accent ;
  - repos par défaut ;
  - pas des charges (2,5 / 1,25 / 1 / 0,5 kg) ;
  - bip et vibration ;
  - écran allumé pendant la séance ;
  - sauvegarde JSON.

## Types d'exercices

| Type | Ce qu'on note |
|---|---|
| Charge | kg × répétitions |
| Poids du corps | répétitions, avec lest (+ kg) ou assistance (− kg) ; « PdC » sans lest |
| Durée | secondes (gainage, cardio), avec minuteur ▶ |
| Étirement | maintien en secondes, éventuellement de chaque côté, avec séquence guidée |

## Pendant la séance

- Les séries sont **préremplies avec la dernière séance** de l'exercice, rappelée dans l'en-tête (« dernière fois : 62,5 × 10 »), sinon avec la cible du programme.
- On règle avec − / +, ou en touchant la valeur pour la taper. Changer la charge ou les répétitions d'une série met à jour les séries suivantes non validées qui avaient la même valeur.
- ✓ **valide** la série et lance le **minuteur de repos**. Sa durée se règle par exercice dans le menu ⋮, sinon c'est la valeur par défaut. Si la série bat un record, un bandeau « Nouveau record » l'annonce : charge max, 1RM estimé, répétitions max à lest égal, durée max.
- Toucher le numéro d'une série la passe en échauffement (« É », non comptée), ou permet de la supprimer.
- Menu ⋮ d'un exercice : monter, descendre, repos, fiche, retirer. Menu ⋮ de la séance : étirements guidés, renommer, abandonner.
- **Minuteur guidé** (▶ sur une série chronométrée, « Guider » pour les étirements) : préparation, maintien, changement de côté, bip et vibration. Les séries sont validées au fil de la séquence.
- **Terminer** affiche un résumé (durée, séries, volume) et propose une note. Les séries non validées sont retirées.
- Tout est enregistré à chaque modification : on peut quitter l'écran ou l'app, ou redémarrer le téléphone, puis reprendre depuis l'Accueil.

## Minuteur de repos

- L'heure de fin est enregistrée et une alarme (`AlarmManager`, réveil compris) la déclenche à l'heure exacte, **même écran éteint**. Vérifié sur le Trekker-M1 Core.
- Une notification persistante affiche le compte à rebours, avec **+15 s** et **Passer**.
- À la fin : vibration, double bip (réglables) et notification « Repos terminé ».
- Sur Android 12+, l'alarme est exacte si l'autorisation « alarmes et rappels » est donnée, sinon elle arrive à quelques secondes près. Sur Android 13+, l'autorisation des notifications est demandée à la première série.

## Données

| Donnée | Où |
|---|---|
| Exercices, programmes, séances, séries | SQLite `seances.db` (`data/Store.kt`) |
| Bibliothèque préremplie | `assets/exercices.json`, copiée dans la base au premier lancement |
| Réglages, repos en cours | SharedPreferences |

**Sauvegarde** (Réglages) : **Exporter** écrit tout dans un fichier JSON. **Importer** remplace les données actuelles, après confirmation : c'est fait pour passer d'un téléphone à l'autre.

Les calculs (`stats/Stats.kt` : 1RM d'Epley, records, courbes, semaines et série, muscles récents) sont en Kotlin pur, sans `java.time` (absent d'Android 6), et testés sur JVM.

## Limites

- Unité : kg seulement.
- Pas de programme sur plusieurs semaines avec progression automatique des charges, ni de suivi du poids de corps.
- Importer une sauvegarde remplace tout : pas de fusion.
