# Tâches

Tâches du jour, listes et rappels. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce et aucun accès réseau : les tâches restent sur le téléphone, dans une base SQLite.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:taches:assembleRelease
adb install -r apps/taches/build/outputs/apk/release/taches-release.apk
./gradlew :apps:taches:testDebugUnitTest      # dates, vues, répétitions, rappels, « Plus tard »
```

## Fonctions

- **Aujourd'hui** : les tâches en retard (en rouge) puis celles du jour, toutes listes confondues, et celles terminées dans la journée.
- **Listes** : une puce par liste, « Toutes », et « + » pour en créer une. Appui long sur une puce : renommer ou supprimer. La liste « Perso » est créée au premier lancement. Sections : En retard, Aujourd'hui, À venir, Sans date, puis **Terminées**, repliable, avec « Vider ».
- **Ajout rapide** : le champ en bas ajoute une tâche à la liste affichée (dans Aujourd'hui : pour aujourd'hui). ⋮ ouvre la fiche complète.
- **Ligne d'une tâche** : la case la coche (avec « Annuler »), toucher ouvre la fiche, glisser la poignée réordonne (dans une liste précise), balayer supprime (avec « Annuler »).
- **Fiche** : titre, note, liste, échéance, rappel (heure), répétition (chaque jour, en semaine, chaque semaine, chaque mois, chaque année). Un rappel ou une répétition sans échéance la met à aujourd'hui (ou demain si l'heure est passée).
- **Tâches qui se répètent** : cochée, la tâche n'est pas terminée ; son échéance avance et le rappel garde son heure. Une tâche en retard rattrape jusqu'à aujourd'hui. Le 31 du mois devient le dernier jour des mois plus courts, puis revient au 31 ; le 29 février devient le 28 les autres années.
- **Rappels** : une notification à l'heure dite, même téléphone en veille, avec **Fait** et **Plus tard** (une heure plus tard, ou demain 9 h passé 21 h). Les rappels manqués téléphone éteint arrivent au redémarrage ; au-delà de 12 h de retard, ils sont regroupés en un résumé.
- Un bandeau prévient quand les rappels sont empêchés : notifications coupées, ou alarmes à l'heure exacte refusées (Android 12 et plus).
- **Raccourcis** (appui long sur l'icône, Android 7.1 et plus) : « Nouvelle tâche », « Aujourd'hui ».

## Pour les autres apps de la suite

`fr.taches.action.ADD` ouvre la fiche d'une nouvelle tâche, avec `Intent.EXTRA_TITLE` (titre) et `Intent.EXTRA_TEXT` (note). L'activité est protégée par `fr.suite.permission.SUITE` : seules les apps signées avec la clé de la suite peuvent l'ouvrir. Notes s'en sert pour « Créer une tâche ».

## Autorisations

- `POST_NOTIFICATIONS` : les rappels (demandée au premier rappel, Android 13 et plus).
- `SCHEDULE_EXACT_ALARM` : le rappel à la minute près. Sans elle, il peut arriver quelques minutes en retard.
- `RECEIVE_BOOT_COMPLETED` : reprogrammer les rappels après un redémarrage.

## Organisation

- `data/Tasks.kt` : Kotlin pur et testé. Dates locales aaaammjj, vues, répétitions, rappels, « Plus tard », libellés.
- `data/Db.kt` : tables `lists` et `tasks` en SQLite. `data/Prefs.kt` : thème, liste choisie, section Terminées.
- `alarm/Scheduler.kt` : une seule alarme Android, celle du prochain rappel. `alarm/Notifier.kt` : notifications. `alarm/ReminderReceiver.kt` : rappel, « Fait », « Plus tard ». `alarm/BootReceiver.kt` : redémarrage, changement d'heure, mise à jour.
- `ui/MainActivity` (deux onglets, ajout rapide, listes), `ui/EditActivity` (fiche), `ui/TasksAdapter`.

## Limites

- Pas de sous-tâches, d'étiquettes ni de priorités.
- La répétition n'a pas d'intervalle réglable dans la fiche (tous les 2 jours, etc.) : la base et la logique le prévoient déjà.
- Pas de widget d'écran d'accueil.
