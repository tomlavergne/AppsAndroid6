# Agenda

Mois, Semaine et Planning sur le calendrier d'Android. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Aucune bibliothèque tierce. Les événements sont dans le calendrier du téléphone (`CalendarContract`) : un compte synchronisé (Google, DAVx⁵…) y apparaît aussi.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:agenda:assembleRelease
adb install -r apps/agenda/build/outputs/apk/release/agenda-release.apk
./gradlew :apps:agenda:testDebugUnitTest      # dates, jours fériés, iCal, répétitions, colonnes, anniversaires
```

## Fonctions

- **Mois** : grille de 6 semaines, points de couleur par jour, jours fériés soulignés ; la liste du jour choisi en dessous. Balayer change de mois.
- **Semaine** : heures de la journée, événements côte à côte quand ils se chevauchent, ligne de l'heure actuelle ; en haut, la journée entière (toucher un jour : tout le jour). Toucher une case vide crée un événement à cette heure.
- **Planning** : les jours à venir qui ont quelque chose, chargés 90 jours à la fois (jusqu'à 2 ans).
- **Événement** : titre, journée entière ou heures, répétition (chaque jour, semaine, mois, année, avec intervalle et fin), rappels, lieu (ouvert dans Carte), notes, agenda. Pour un événement répété : modifier ou supprimer « cet événement seulement » ou « tous ».
- **Agendas** : un agenda « Agenda » est créé sur le téléphone ; on en ajoute d'autres, en couleur. Ceux des comptes du téléphone sont affichés aussi. Chacun peut être masqué.
- **Abonnements iCal** : une adresse `https://` ou `webcal://` (agenda Google partagé, emploi du temps…) devient un agenda en lecture seule, mis à jour toutes les 6 heures sur Wi-Fi, ou à la demande.
- **Import .ics** : depuis le menu, ou en ouvrant un fichier .ics depuis un mail ou un téléchargement. Un événement déjà importé (même UID) n'est pas dupliqué.
- **Jours fériés français**, calculés sur le téléphone (Pâques, Ascension, Pentecôte comprises).
- **Anniversaires des contacts** (désactivés par défaut ; l'accès aux contacts n'est demandé qu'à l'activation).
- **Tâches** : les tâches à échéance de l'app Tâches, cochables ; toucher en ouvre la fiche dans Tâches.
- **Raccourcis** (appui long sur l'icône, Android 7.1 et plus) : « Nouvel événement », « Aujourd'hui ».

## Autorisations

- `READ_CALENDAR`, `WRITE_CALENDAR` : les événements.
- `READ_CONTACTS` : les anniversaires, seulement si on les affiche.
- `INTERNET` : les abonnements iCal.
- `POST_NOTIFICATIONS` : les rappels (Android 13 et plus). Les rappels sont déclenchés par le calendrier d'Android ; si une autre app d'agenda est installée, elle peut notifier aussi : « Notifications » se coupe dans les réglages.
- `RECEIVE_BOOT_COMPLETED` : garder la mise à jour des abonnements après un redémarrage.

## Organisation

- `data/Days.kt`, `Holidays.kt`, `Ics.kt`, `Rules.kt`, `Item.kt` : Kotlin pur et testé.
- `data/Cal.kt` : lecture et écriture dans le calendrier d'Android. `data/Sources.kt` : événements, tâches, anniversaires et fériés réunis.
- `sync/` : abonnements iCal (`SyncJob`, toutes les 6 h). `alarm/` : notifications des rappels.
- `ui/` : `MainActivity` (3 onglets), `MonthView`, `WeekView`, `DetailActivity`, `EditActivity`, `CalendarsActivity`, `ImportActivity`.
