# Messages : SMS et MMS

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23) et remplace l'app SMS du téléphone : elle doit être choisie comme **app SMS par défaut**, sinon Android lui refuse les messages. APK release d'environ 2,4 Mo, sans bibliothèque tierce.

Permissions :
- SMS et MMS (envoi, réception, lecture) ;
- contacts, pour les noms et les suggestions ;
- état du téléphone, pour le double SIM ;
- notifications ;
- Internet, car les MMS passent par les données mobiles.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:messages:assembleRelease
adb install -r apps/messages/build/outputs/apk/release/messages-release.apk
./gradlew :apps:messages:testDebugUnitTest      # PDU MMS, GSM-7, numéros, sauvegarde
```

Au premier lancement, « Choisir Messages » ouvre la question du système. L'app demande ensuite les autorisations : sous Android 6 à 9, le rôle d'app par défaut ne les accorde pas d'office.

## Onglets

- **Conversations** :
  - les épinglées en premier, puis de la plus récente à la plus ancienne ;
  - un point pour les non lues ;
  - **recherche** dans les noms, les numéros et le texte des SMS et MMS. Toucher un résultat ouvre la conversation sur le message, surligné ;
  - **glisser** une conversation l'archive, avec « Annuler » ;
  - **appui long** pour sélectionner : épingler, archiver, marquer lu, bloquer, supprimer ;
  - « Nouveau » : destinataires choisis parmi les contacts ou tapés. À plusieurs, le message part en MMS de groupe ;
  - les **archives** sont cachées derrière le bouton d'archive en haut à droite : mêmes gestes, et glisser une conversation la désarchive. Retour revient à la liste.
- **Programmés** : envois à venir. Toucher un envoi permet de l'envoyer maintenant, de changer la date ou le texte, ou de le supprimer.
- **Réglages** :
  - thème et couleur d'accent ;
  - SIM d'envoi par défaut ;
  - accusés de réception ;
  - longs messages en MMS au-delà de N SMS ;
  - remplacement des caractères spéciaux ;
  - compteur ;
  - notifications ;
  - numéros bloqués ;
  - app par défaut ;
  - sauvegarde.

## Conversation

- Bulles avec séparateurs de jour ; nom de l'expéditeur dans les groupes ; heure et état sous le dernier message d'une série (« Envoi… », « Distribué », « Échec · toucher pour réessayer »).
- **Trombone** : photo ou vidéo de la galerie, appareil photo, audio. Les photos sont recompressées en JPEG pour tenir dans la limite MMS de l'opérateur (300 Ko le plus souvent, lue dans la configuration de la SIM). Une vidéo ou un son trop lourds sont refusés avec un message.
- **SIM** : avec deux cartes, un bouton « 1 » / « 2 » dans la zone de saisie choisit la SIM. La conversation reprend celle du dernier message.
- **Compteur** : caractères restants et nombre de SMS (« 12/2 »), ou « MMS ».
- **Appui long sur Envoyer** : programmer l'envoi (date puis heure).
- Appui long sur un message : copier, transférer, renvoyer, détails, supprimer. Toucher une photo ou une vidéo l'ouvre dans l'app adaptée.
- Menu : appeler, épingler, archiver, bloquer, participants, supprimer la conversation.

## Notifications

Il y a une notification par conversation, avec les messages non lus (style « messagerie » d'Android). Elle propose deux actions :
- **Répondre** : réponse directe, sans ouvrir l'app ;
- **Lu**.

La notification n'apparaît pas si la conversation est déjà ouverte à l'écran. Un échec d'envoi a sa propre notification.

L'app répond aussi aux demandes des autres apps :
- « Répondre par SMS » pendant un appel ;
- les liens `sms:` / `smsto:` ;
- les partages de texte, de photo, de vidéo et de son.

## SMS et MMS

| Cas | Envoi |
|---|---|
| Un destinataire, texte seul | SMS (découpé en plusieurs si besoin) |
| Pièce jointe, plusieurs destinataires, adresse e-mail | MMS |
| Texte de plus de N SMS (réglage) | MMS |

- **Alphabet GSM** : un SMS fait 160 caractères (153 par morceau). Un seul caractère hors alphabet le fait passer à 70 (67 par morceau) : par exemple ê, œ, ’ ou un émoji. É, è, à et ù font partie de l'alphabet. Avec « Remplacer les caractères spéciaux », ê devient e, œ devient oe et ’ devient '. Les émojis restent tels quels.
- **MMS** : un encodeur et un décodeur PDU écrits à la main (`mms/PduEncoder.kt`, `mms/PduParser.kt`, norme OMA-MMS-ENC 1.2). L'envoi et le téléchargement passent par le service MMS d'Android (`SmsManager.sendMultimediaMessage` / `downloadMultimediaMessage`), qui gère l'APN de l'opérateur.
- **Réception d'un MMS** : l'avis est enregistré tout de suite, puis le message est téléchargé. Une fois récupéré, il remplace l'avis et un accusé est envoyé au centre MMS. Si le téléchargement échoue, la bulle propose « toucher pour le télécharger ».
- **Blocage** : la liste du système sur Android 7+ (partagée avec le téléphone, elle bloque aussi les appels), une liste propre à l'app sous Android 6. Un message d'un numéro bloqué n'est jamais enregistré.
- **Envois programmés** : un travail WorkManager par message. Il survit au redémarrage. Les pièces jointes sont copiées dans l'app.

## Données

| Donnée | Où |
|---|---|
| SMS, MMS, conversations | Base Telephony d'Android, partagée avec les autres apps SMS (`data/Threads.kt`) |
| Archivage, épingles, envois programmés, numéros bloqués (Android 6) | SQLite `messages.db` (`data/Store.kt`) |
| Réglages | SharedPreferences |

Les messages restent dans la base du système. Revenir à une autre app SMS les y laisse intacts, y compris ceux envoyés et reçus par Messages.

**Sauvegarde** (Réglages) :
- **Exporter** écrit un fichier JSON avec :
  - tous les SMS et MMS, pièces jointes comprises (en base64) ;
  - l'état des conversations ;
  - les envois programmés ;
  - les réglages.
- **Importer** ajoute les messages absents, sans doublons et sans rien effacer. L'app doit être celle par défaut.
- Fichier et import sont traités message par message : une grosse sauvegarde ne charge jamais tout en mémoire.

La logique pure est en Kotlin sans Android et testée sur JVM :
- PDU MMS ;
- comptage et simplification GSM-7 ;
- numéros (06… ⇄ +336…) ;
- format de sauvegarde.

## Limites

- **Pas de RCS** : Android ne l'ouvre pas aux apps tierces.
- **Envois programmés** : l'heure est tenue à la minute près, car Android peut regrouper les réveils quand le téléphone est en veille.
- **MMS** : ils dépendent de l'APN de l'opérateur et des données mobiles. Sans données mobiles (Wi-Fi seul), ils ne partent pas.
- **MMS de groupe reçus** : si le téléphone ne connaît pas ton propre numéro (fréquent), un groupe peut t'inclure parmi les participants.
- **Recherche** : les 100 derniers messages correspondants.
- **Conversation** : elle charge les 200 derniers messages, puis 200 de plus en remontant tout en haut.
- **Envoi programmé importé** : il arrive sans ses pièces jointes.
- **Testé sur Trekker-M1 Core (Android 6)** : lancement et écran d'accueil seulement, sans SIM. L'envoi et la réception de SMS et MMS restent à vérifier sur un téléphone avec SIM.
