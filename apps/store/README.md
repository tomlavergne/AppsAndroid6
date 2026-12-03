# Store

Installe et met à jour les apps de la suite. Le catalogue (`index.json`) et les APK sont publiés
sur GitHub Releases, dans le dépôt public `suite-store`.

## Deux modes
- **Intégré au téléphone** (`/system/priv-app`, image de l'intégrateur) : le Store a
  `INSTALL_PACKAGES` et `DELETE_PACKAGES`. Il installe et désinstalle **sans confirmation**, et la
  vérification quotidienne installe seule les mises à jour, quand le téléphone est en charge et en Wi-Fi.
- **App ordinaire** (installée par `adb` ou à la main) : chaque installation se confirme sur
  l'écran d'Android. Il faut d'abord autoriser l'installation :
  - Android 6-7 : activer « Sources inconnues » ;
  - Android 8+ : autoriser le Store dans les réglages d'Android.

  La vérification quotidienne envoie une notification.

## Sécurité
- Toutes les apps sont signées avec la **clé de production de la suite** :
  - `~/.android-suite/suite-release.jks` ;
  - `~/.android-suite/signing.properties` ;
  - à sauvegarder hors du Mac, car sans elle plus aucune mise à jour n'est possible.

  Sans ce fichier, `assembleRelease` échoue volontairement. On peut aussi donner son chemin par la variable `SUITE_SIGNING`.
- Le Store vérifie, avant d'installer :
  - le SHA-256 du fichier, d'après le catalogue ;
  - le nom du paquet ;
  - le versionCode ;
  - le certificat, qui doit être le même que celui du Store.
- Le catalogue n'est lu qu'en https.

## Versions
- `versionCode` = nombre de commits du dépôt AndroidSuite. Il est calculé par le plugin de convention, et augmente à chaque commit.
- `versionName` = celui de l'app, suivi du hash court du commit : « 1.0 (69966d2) ».

## Publier (`tools/store.py`)
Préparation, une seule fois :
1. Créer le dépôt public `suite-store` sur GitHub.
2. Le cloner à côté de ce dépôt (`../suite-store`). Sinon, indiquer son chemin dans `SUITE_STORE_REPO`.
3. `brew install gh`, puis `gh auth login`.

Pour chaque publication :
```sh
python3 tools/store.py publish --dry-run       # construit et affiche le catalogue, sans rien envoyer
python3 tools/store.py publish                 # toutes les apps qui ont changé
python3 tools/store.py publish contacts --beta # une app, sur le canal bêta
python3 tools/store.py promote contacts 120    # la bêta 120 passe en stable
python3 tools/store.py withdraw contacts 120   # version retirée : elle n'est plus proposée
python3 tools/store.py list
```
- Une app n'est publiée que si son code est commité, et si sa version est plus récente que la dernière publiée.
- **Retrait** : Android ne sait pas revenir à une version plus ancienne sans tout désinstaller. On retire la version, on commite le correctif ou un revert, puis on republie. Le versionCode, plus élevé, remplace la version retirée.
- Une app est publiable si son dossier contient `store.properties` : nom, résumé et description.

## Canaux
Un téléphone en « Stable » ne voit que les versions stables. Un téléphone en « Bêta » voit aussi les bêtas. Le canal se choisit dans les réglages du Store.

## Rapports de plantage
Le module `core/crash` est ajouté automatiquement à toutes les apps.
- Il garde le rapport sur le téléphone : nom et version de l'app, modèle, Android, lignes de code. Le message d'erreur n'y est pas, pour qu'aucune donnée personnelle ne passe.
- Au démarrage suivant, il le remet au Store, par un broadcast protégé par la permission signature `fr.suite.permission.CRASH`.
- Le Store l'envoie en POST JSON à `crashUrl`, l'adresse donnée dans le catalogue. Il le fait seulement si l'utilisateur a accepté, ce qui est refusé par défaut. Sans adresse, les rapports restent consultables et partageables dans les réglages.

## Intégrateur
`python3 tools/store.py bundle` produit `dist/suite-<date>.zip`, qui contient :
- les APK, rangés par dossier système ;
- `privapp-permissions-suite.xml` ;
- `default-permissions-suite.xml` ;
- `INTEGRATION.md`, qui donne l'emplacement des fichiers, les apps par défaut et l'empreinte de la clé.
