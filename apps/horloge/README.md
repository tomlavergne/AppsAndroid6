# Horloge

Réveils, horloges du monde, minuteur et chronomètre. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Elle n'utilise que les API d'Android, sans bibliothèque tierce. Elle remplace l'horloge d'origine du téléphone.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:horloge:assembleRelease
adb install -r apps/horloge/build/outputs/apk/release/horloge-release.apk
./gradlew :apps:horloge:testDebugUnitTest      # prochaine sonnerie, heure d'été, libellés, fuseaux, chrono
```

## Horloge

- L'heure en grand, la date, et le prochain réveil. Le toucher ouvre l'onglet Réveils.
- **Horloges du monde** : + pour ajouter une ville. La liste en compte environ 65, dont les DOM-TOM, et la recherche ignore les accents. Chaque ville affiche son heure, son décalage (« +8 h », « −6 h », « +4 h 45 ») et le jour (« Demain », « Hier »). Un toucher sur une ville permet de la retirer.

## Réveils

- En haut, le prochain réveil : « Demain à 7:00 · Sonne dans 9 h 12 min ». L'icône de réveil d'Android s'affiche dans la barre d'état. Un interrupteur sur chaque réveil l'active ou le désactive.
- **Réglages d'un réveil** :
  - l'heure, sur 24 h ;
  - les jours : aucun pour un réveil unique, qui se désactive après avoir sonné ;
  - un nom ;
  - le **son** : une sonnerie du téléphone, un fichier audio ou la sonnerie de réveil par défaut ;
  - le **volume progressif**, de 10 % à 100 % en 30 secondes ;
  - le **vibreur** ;
  - la durée du **rappel** : 5 à 30 minutes.
- **Sonnerie** :
  - L'écran de sonnerie s'affiche même sur le téléphone verrouillé et allume l'écran. Il propose deux boutons : « Rappel » et « Arrêter ». Retour ne l'arrête pas.
  - Le son passe par le canal « réveil » d'Android : il suit le volume des alarmes, pas celui des sonneries.
  - Sans réponse au bout de 10 minutes, la sonnerie s'arrête et une notification « Réveil manqué » s'affiche.
  - Un réveil qui aurait dû sonner pendant que le téléphone était éteint ne sonne pas s'il a plus de 30 minutes de retard : il est signalé comme manqué.
- **Rappel** : une notification indique l'heure du rappel et propose « Annuler le rappel ».
- Si un réglage du téléphone empêche les réveils de bien fonctionner, un encadré l'indique avec un bouton « Régler ». Il peut s'agir des notifications coupées, des alarmes à l'heure exacte refusées (Android 12) ou de l'écran plein écran refusé (Android 14+).

## Minuteur et chrono

Une bascule en haut de l'onglet passe de l'un à l'autre.

- **Minuteur** :
  - La durée se règle avec les roues (heures, minutes, secondes) ou les durées toutes prêtes : 1, 3, 5, 10, 15 et 30 minutes.
  - Pendant qu'il tourne, un anneau montre le temps restant, avec l'heure de fin. Trois boutons : pause, « +1 » (une minute de plus) et arrêt.
  - Une notification montre le décompte et propose « Arrêter ».
  - À la fin, le minuteur sonne comme un réveil, avec « +1 min » ou « Arrêter ».
- **Chrono** :
  - Boutons : démarrer et pause, tour, remise à zéro.
  - Chaque tour affiche sa durée et le temps total. Le meilleur tour est en vert, le moins bon en rouge.
  - Le chrono continue quand l'app est fermée.

## Pour les autres apps

L'app répond aux demandes standard d'Android, qui étaient traitées par l'horloge d'origine :
- **Afficher les réveils** et **afficher les minuteurs** (`SHOW_ALARMS`, `SHOW_TIMERS`) : ouvre l'onglet correspondant.
- **Régler un réveil** (`SET_ALARM`) : ouvre l'écran du réveil prérempli. Il ne s'enregistre que sur « Enregistrer ».
- **Lancer un minuteur** (`SET_TIMER`) : le minuteur démarre directement.

Pour régler un réveil ou un minuteur, l'app qui fait la demande doit avoir la permission `com.android.alarm.permission.SET_ALARM`.

## Organisation

- **`data/`**
  - `Alarm.kt` : prochaine sonnerie (jours, rappel, heure d'été), libellés, sauvegarde. Kotlin pur, testé.
  - `Clocks.kt` : villes, décalages, affichage du minuteur et du chrono, tours. Kotlin pur, testé.
  - `Store.kt` : réveils, villes, état du minuteur et du chrono.
- **`alarm/`**
  - `Scheduler.kt` : programme auprès d'Android le prochain réveil (`setAlarmClock`, à l'heure exacte même en veille) et la fin du minuteur.
  - `AlarmReceiver.kt` : sonneries programmées.
  - `BootReceiver.kt` : reprogrammation après un redémarrage ou un changement d'heure.
  - `RingService.kt` : service au premier plan qui joue le son et fait vibrer.
  - `RingActivity.kt` : écran de sonnerie.
  - `Notifs.kt` : notifications.
  - `Timer.kt` : commandes du minuteur.
- **`ui/`** : les trois onglets et `EditAlarmActivity`.

## Limites

- Le chrono repart du temps cumulé après un redémarrage du téléphone : le temps écoulé pendant que le téléphone était éteint n'est pas compté.
- Avec un fichier audio choisi comme sonnerie, l'app garde l'autorisation de le lire. Si le fichier est supprimé, la sonnerie de réveil par défaut prend le relais.
