# Authentificateur

Codes de double authentification (TOTP et Steam Guard). App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Pas d'accès à Internet : les clés restent sur le téléphone. Seule bibliothèque tierce : ZXing (Apache 2.0) pour lire et dessiner les QR codes.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:auth:assembleRelease
adb install -r apps/auth/build/outputs/apk/release/auth-release.apk
./gradlew :apps:auth:testDebugUnitTest      # codes, liens otpauth, sauvegardes, imports
```

## Fonctions

- **Liste des comptes** triée par nom : lettre du service dans un disque, code toujours visible, compteur des secondes restantes (le code pâlit dans les 5 dernières). Toucher un compte copie son code ; le presse-papiers est vidé au bout d'une minute. La recherche apparaît à partir de 6 comptes.
- **Ajouter** (bouton +) : scanner le QR code du site, lire un QR code dans une image (capture d'écran), saisir la clé à la main (avec 8 chiffres, 60 s et SHA-256/512 en réglages avancés), ou importer depuis une autre app. Un lien `otpauth://` touché dans le navigateur ouvre aussi l'app.
- **Appui long sur un compte** : renommer, montrer son QR code (pour l'ajouter dans une autre app), supprimer.
- **Menu ⋮** :
  - **Sauvegarder** : un fichier chiffré par un mot de passe (8 caractères au moins), enregistré où tu veux. Un bandeau le rappelle tant qu'un compte ajouté n'est pas sauvegardé.
  - **Importer un fichier** : sauvegarde d'Authentificateur, export d'Aegis (chiffré ou non), export de 2FAS (chiffré ou non), ou fichier texte de liens `otpauth://`. Les comptes déjà présents ne sont pas dupliqués.
  - **Transférer vers un autre téléphone** : QR codes au format de Google Authenticator (8 comptes par QR code), lisibles aussi par Aegis, 2FAS et Authentificateur ; un QR code à part par compte Steam. Les QR codes de transfert de Google Authenticator se scannent de la même façon.

## Sécurité

- Les comptes sont chiffrés (AES-GCM) par une clé aléatoire, elle-même chiffrée par une clé du Keystore d'Android liée au verrouillage du téléphone. L'app demande le code, le schéma ou l'empreinte du téléphone à l'ouverture.
- Sans verrouillage d'écran sécurisé, l'app ne s'ouvre pas et propose d'en régler un.
- Si le verrouillage du téléphone est retiré, Android détruit la clé : les comptes deviennent illisibles. Seule une sauvegarde permet de les retrouver (« Repartir de zéro », puis importer).
- Le coffre se referme 30 s après avoir quitté l'app. Pas de captures d'écran ni d'aperçu dans les apps récentes.
- Sauvegardes : scrypt (N = 32768, r = 8, p = 1) et AES-GCM, comme Aegis.

## Organisation

- `data/` : Kotlin pur et testé. `Otp` (codes, Base32), `OtpUri` (liens otpauth, QR codes de transfert Google), `Crypto` (scrypt, PBKDF2, AES-GCM), `Backup` (sauvegardes, imports Aegis et 2FAS), `Account`, `Prefs`.
- `vault/Vault.kt` : le coffre chiffré et la clé du Keystore.
- `ui/MainActivity` (liste, déverrouillage, sauvegarde, import), `ui/AddActivity` (saisie), `ui/ScanActivity` (caméra), `ui/TransferActivity` (QR codes de transfert), `ui/Qr` (ZXing), `ui/AccountAdapter`.

## Limites

- Pas de codes à compteur (HOTP).
- Pas d'icônes de services : la première lettre suffit, et rien n'est téléchargé.
- Pas d'export au format d'Aegis : la sauvegarde ne se relit que dans Authentificateur.
