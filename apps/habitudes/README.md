# Habitudes

Suivre ses habitudes jour après jour. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce et aucun accès réseau : tout reste dans une base SQLite sur le téléphone.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:habitudes:assembleRelease
adb install -r apps/habitudes/build/outputs/apk/release/habitudes-release.apk
./gradlew :apps:habitudes:testDebugUnitTest      # dates, séries, taux, fréquences, rappels
```

## Fonctions

- **Types** : oui/non ; quantité à atteindre chaque jour (objectif et unité, « 8 verres ») ; à éviter (on ne note que les écarts : chaque jour sans écart compte).
- **Fréquence** : chaque jour, certains jours de la semaine, ou un nombre de fois par semaine ou par mois.
- **Liste** : regroupée par moment de la journée (matin, après-midi, soir) quand il y en a ; les 7 derniers jours en pastilles à toucher ; série en cours. Glisser (appui long) pour changer l'ordre.
- **Séries** : comptées en périodes. Pour « 3 fois par semaine », ce sont des semaines réussies ; les jours non prévus ne cassent rien ; la période en cours ne casse pas la série tant qu'elle n'est pas finie ; la première période entamée avant la création n'est pas un échec.
- **Fiche** : série en cours, meilleure série, taux sur 30 jours et sur un an, calendrier du mois (toucher un jour le corrige, même avant la création), année écoulée en cases colorées.
- **Archives** : une habitude archivée garde son historique, sans rappel ni bilan.
- **Rappels** : à l'heure choisie, les jours prévus, seulement si ce n'est pas déjà fait ; « Fait » (ou « +1 » pour une quantité) depuis la notification.
- **Bilan du soir** (menu ⋮) : à l'heure choisie, une notification liste les habitudes du jour pas encore faites.

## Autorisations

- `POST_NOTIFICATIONS` : rappels et bilan (Android 13 et plus).
- `SCHEDULE_EXACT_ALARM` : rappels à l'heure exacte (Android 12 et plus ; sinon à quelques minutes près, et un bandeau le signale).
- `RECEIVE_BOOT_COMPLETED` : reprogrammer après un redémarrage.

## Organisation

- `data/Days.kt` et `data/Habits.kt` : Kotlin pur et testé (jours sans java.time, fréquences, séries, taux, rappels).
- `data/Db.kt` : SQLite (habitudes et valeurs par jour).
- `alarm/` : une seule alarme Android (le prochain rappel ou bilan), notifications et leurs boutons.
- `ui/` : `MainActivity` (liste) et `ArchiveActivity`, `HabitActivity` (fiche), `EditActivity`, `Views.kt` (semaine, mois, année), `Tap.kt` (noter un jour).
