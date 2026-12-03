# Téléphone : appels

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23) et remplace le composeur du téléphone. Elle doit être choisie comme **app de téléphone par défaut** : sinon Android ne lui confie ni les appels entrants ni l'écran d'appel. L'APK release pèse environ 2,2 Mo, sans bibliothèque tierce.

Permissions :
- appels (passer, décrocher, état du téléphone) ;
- journal d'appels, en lecture et en écriture, pour effacer et marquer les appels manqués comme vus ;
- contacts, en lecture seule ;
- notifications et affichage plein écran, pour l'appel entrant sur l'écran verrouillé ;
- sortie audio et Bluetooth.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:phone:assembleRelease
adb install -r apps/phone/build/outputs/apk/release/phone-release.apk
./gradlew :apps:phone:testDebugUnitTest      # T9, regroupement, filtrage, numéros
```

Au premier lancement, « Choisir Téléphone » ouvre la question du système. L'app demande ensuite les autorisations : sous Android 6 à 9, le rôle d'app par défaut ne les accorde pas d'office.

## Onglets

- **Récents** :
  - le journal, avec les appels successifs du même numéro le même jour regroupés en « Alice (3) » ;
  - puces **Tous / Manqués** ;
  - toucher une ligne rappelle, et ⓘ ouvre la fiche : historique, Appeler, Message, Contact ou Ajouter, Bloquer, Supprimer ;
  - **appui long** : Message, Copier le numéro, Bloquer, Supprimer du journal ;
  - ⋮ « Effacer tout le journal ».
- **Contacts** :
  - les favoris d'abord, puis tous les contacts qui ont un numéro ;
  - recherche par nom, par numéro, ou en T9 ;
  - toucher un contact ouvre ses numéros, chacun avec Appeler et Message ;
  - pour créer ou modifier un contact, ou le mettre en favori, l'app ouvre l'app Contacts.
- **Réglages** :
  - thème et couleur d'accent ;
  - filtrage des numéros masqués, des numéros inconnus et des démarcheurs ;
  - numéros bloqués ;
  - messagerie vocale ;
  - son des touches ;
  - réglages d'appel d'Android, notifications, app par défaut.

Le bouton rond ouvre le **clavier** :
- appui long sur 0 pour « + », sur 1 pour la messagerie vocale ;
- l'effacement efface tout sur un appui long ;
- Appeler avec le clavier vide reprend le dernier numéro composé ;
- au-dessus des touches, des suggestions en T9 : « 5326 » trouve Jean, « 52 » Jean-Baptiste par ses initiales, « 0612 » un numéro.

## Écran d'appel

- **Entrant** : glisser le rond vers le haut pour décrocher, vers le bas pour refuser. Un simple toucher montre le geste. Sur l'écran verrouillé, l'écran d'appel s'affiche par-dessus.
- **En cours** :
  - chrono ;
  - micro coupé ;
  - clavier (tonalités DTMF, pour les serveurs vocaux) ;
  - haut-parleur, ou choix de la sortie (téléphone, casque, Bluetooth) quand un appareil Bluetooth est connecté ;
  - mise en attente ;
  - ajout d'un appel ;
  - raccrocher.

  L'écran s'éteint contre l'oreille. Retour laisse l'appel en arrière-plan ; la notification permet d'y revenir.
- **Double appel** : l'autre appel s'affiche en bandeau, avec **Basculer**, et **Fusionner** pour une conférence quand l'opérateur le permet.
- **SIM** : l'app utilise toujours la SIM choisie dans Android. Si Android est réglé sur « Demander à chaque fois », l'écran d'appel propose les SIM.

## Filtrage et blocage

- Les appels filtrés sont rejetés et restent visibles dans Récents.
- Les contacts passent toujours, sauf ceux de la liste bloquée.
- Les démarcheurs sont reconnus à leurs préfixes réservés par l'Arcep : 0162, 0163, 0270, 0271, 0377, 0378, 0424, 0425, 0568, 0569, 0948, 0949.
- **Android 7 et plus** : le filtre passe par le service de filtrage d'Android, et l'appel ne sonne pas. La liste bloquée est celle du système, partagée avec Messages.
- L'app Contacts de la suite confie à Téléphone le blocage d'un contact. Téléphone demande toujours confirmation avant de bloquer.
- **Android 6** : ce service n'existe pas. L'app rejette l'appel dès son arrivée, et la sonnerie peut s'entendre une fraction de seconde. La liste bloquée est propre à l'app.

## Notifications

- Appel entrant et appel en cours.
- **Appels manqués**, avec Rappeler et Message. Message ouvre l'app SMS par défaut.
- **Message vocal en attente**.

Sous Android 6 et 7, Android affiche lui-même les notifications d'appel manqué et de messagerie. Les nôtres prennent le relais à partir d'Android 8, quand Android les confie au composeur. Ouvrir Récents efface la notification d'appels manqués.

## Organisation du code

| Dossier | Contenu |
|---|---|
| `data/` | journal d'appels, contacts, T9, regroupement, filtrage, liste bloquée, réglages |
| `call/` | `CallService` (InCallService), `ScreeningService`, état des appels, appels sortants |
| `notif/` | notifications et leurs boutons |
| `ui/` | onglets, clavier, écran d'appel, fiche d'appel |
