# Mail

Messagerie de la suite. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23).

Pas de bibliothèque de mail : IMAP (RFC 3501), SMTP et MIME sont écrits à la main dans `net/` et `mime/`. Seule dépendance hors interface : WorkManager (androidx), pour la relève et les envois.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:mail:assembleRelease
adb install -r apps/mail/build/outputs/apk/release/mail-release.apk
./gradlew :apps:mail:testDebugUnitTest      # MIME, encodages, réponses IMAP, fils
```

## Fonctions

**Comptes**
- Plusieurs comptes, et une boîte de réception unifiée.
- Les serveurs sont trouvés à partir de l'adresse : fournisseurs connus, puis configuration publiée par le domaine, puis annuaire de Mozilla, puis noms usuels. On peut aussi les saisir à la main.
- Gmail et Outlook peuvent se connecter avec OAuth (voir plus bas). Sinon, Gmail accepte un mot de passe d'application.

**Lecture**
- Messages regroupés en fils de discussion.
- Affichage HTML sans JavaScript.
- Images distantes bloquées tant qu'on ne les demande pas ; on peut choisir de toujours les afficher.
- Les images intégrées (`cid:`) s'affichent toujours.

**Actions**
- Lu ou non lu, étoile, archiver, déplacer, supprimer.
- « Annuler » est proposé pendant 8 secondes.
- Les actions sont faites tout de suite sur le téléphone, puis sur le serveur dès que le réseau le permet.

**Rédaction**
- Répondre, répondre à tous, transférer.
- Brouillons enregistrés sur le téléphone puis copiés dans le dossier Brouillons du serveur.
- Pièces jointes.
- Annulation de l'envoi : de 0 à 30 secondes.
- Envoi programmé.
- Boîte d'envoi, avec nouvel essai automatique.

**Liens et partage**
- Ouvre les liens `mailto:`.
- Reçoit les partages des autres apps : texte et fichiers.
- Propose des destinataires parmi les contacts, si l'accès est accordé, et parmi les correspondants déjà connus.

**Hors ligne**
- Les messages des 7, 30 ou 90 derniers jours sont téléchargés en entier.
- La recherche porte sur le téléphone, puis sur le serveur.

**Relève**
- Toutes les 15 min, 30 min, toutes les heures, ou seulement à l'ouverture.
- Une notification par nouveau message, avec les actions « Lu » et « Supprimer ».

## Connexion Google et Microsoft (OAuth)

Sans identifiants OAuth, l'app fonctionne avec des mots de passe et les boutons « Se connecter avec Google / Microsoft » n'apparaissent pas.

Microsoft refuse les mots de passe pour les comptes Outlook.com et Hotmail. Sans OAuth, ces comptes ne peuvent pas être ajoutés.

Les identifiants ne sont pas dans le dépôt. Ils se placent dans `local.properties`, à la racine :

```properties
mail.google.clientId=1234567890-abcdef.apps.googleusercontent.com
mail.microsoft.clientId=00000000-0000-0000-0000-000000000000
```

### Google

1. Dans la [Google Cloud Console](https://console.cloud.google.com/), crée un projet et active l'**API Gmail**.
2. Sur l'**écran de consentement OAuth** :
   - type « Externe » ;
   - nom de l'app, adresse de contact ;
   - scope `https://mail.google.com/`.
3. Dans **Identifiants**, crée un **ID client OAuth** :
   - type : **Android** ;
   - package : `fr.mail` ;
   - empreinte SHA-1 : celle de la **clé de production**. Pour l'obtenir : `keytool -list -v -keystore <keystore> -alias <alias>`.
4. Copie l'ID client dans `mail.google.clientId`.

   Le schéma de retour (`com.googleusercontent.apps.<id>:/oauth2redirect`) est calculé à la compilation, et le manifeste est mis à jour tout seul.
5. Tant que l'app est « en test » chez Google :
   - seuls les comptes ajoutés comme testeurs peuvent se connecter ;
   - la connexion expire au bout de 7 jours.

   Pour des centaines de téléphones, il faut faire **valider l'app par Google**. Le scope `https://mail.google.com/` est « restreint » : Google demande alors une évaluation de sécurité, qui est payante.

### Microsoft (Outlook, Hotmail, Microsoft 365)

1. Sur [Microsoft Entra](https://entra.microsoft.com/), va dans **Inscriptions d'applications**, puis **Nouvelle inscription**.
   - Comptes pris en charge : « Comptes dans un annuaire organisationnel et comptes Microsoft personnels ».
2. Dans **Authentification**, ajoute une plateforme **Applications mobiles et de bureau** :
   - URI de redirection : `fr.mail://oauth/microsoft` ;
   - active « Autoriser les flux clients publics ».
3. Dans **Autorisations d'API**, ajoute ces autorisations Microsoft Graph déléguées :
   - `IMAP.AccessAsUser.All`,
   - `SMTP.Send`,
   - `offline_access`.
4. Copie l'**ID d'application (client)** dans `mail.microsoft.clientId`.

### Comment se passe la connexion

- La connexion s'ouvre dans le navigateur, avec PKCE et sans secret client.
- Le retour vers l'app passe par `OAuthActivity`.
- Seul le jeton de renouvellement est gardé, chiffré.
- Les jetons d'accès restent en mémoire.

## Vie privée et sécurité

- **Secrets** : mots de passe et jetons sont chiffrés en AES-GCM, avec une clé de l'Android Keystore. Ils ne sont jamais sauvegardés (`allowBackup=false`).
- **Connexions** : toujours chiffrées (SSL/TLS ou STARTTLS obligatoire), avec vérification du nom du serveur. Aucune connexion en clair n'est possible.
- **Recherche des serveurs** : seul le **domaine** de l'adresse est envoyé, jamais l'adresse complète. Il part au domaine lui-même et à l'annuaire de Mozilla (`autoconfig.thunderbird.net`).
- **Affichage** :
  - le JavaScript est désactivé ;
  - les images distantes sont bloquées par défaut ;
  - les liens s'ouvrent dans le navigateur.
- **Données** : les messages téléchargés restent dans les données privées de l'app. Retirer un compte efface sa copie locale.

## Autorisations

- `INTERNET`, `ACCESS_NETWORK_STATE` : relève et envoi.
- `POST_NOTIFICATIONS` (Android 13+) : nouveaux messages, envoi en échec, compte à reconnecter.
- `READ_CONTACTS` (facultatif) : suggestions de destinataires. Elle est demandée la première fois qu'on écrit un destinataire.

## Organisation

- **`mime/`** : Kotlin pur, testé.
  - Lecture et écriture MIME ;
  - encodages (base64, quoted-printable, en-têtes RFC 2047, UTF-7 IMAP) ;
  - texte (aperçu, citations, `mailto:`).
- **`net/`** : `Conn` (TLS), `Imap`, `ImapParse`, `Smtp`, `OAuth`, `Autoconfig`.
- **`data/`** : `Db` (SQLite : comptes, dossiers, messages, fils, brouillons, boîte d'envoi, actions en attente), `Secrets`, `Prefs`.
  - Les corps des messages sont stockés dans des fichiers, à cause de la limite des curseurs sous Android 6.
- **`sync/`** :
  - `Sync` : dossiers, nouveaux messages, drapeaux, corps hors ligne ;
  - `Ops` : actions sur le serveur ;
  - `Sender` : envoi et copie dans Envoyés ;
  - `Session` : connexions et jetons ;
  - `Work` : WorkManager ;
  - `Notifier`.
- **`ui/`** :
  - `MainActivity` : liste et dossiers ;
  - `ThreadActivity` : fil ;
  - `ComposeActivity` ;
  - `AccountActivity` ;
  - `SettingsActivity`.
