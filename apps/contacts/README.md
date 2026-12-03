# Contacts

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23). L'APK release pèse environ 2,2 Mo, sans bibliothèque tierce.

Elle lit et modifie les contacts d'Android : ceux du téléphone, et ceux des comptes synchronisés, comme Google. Elle remplace l'app Contacts du système pour les autres apps : quand Téléphone ou Messages demandent « Voir le contact », « Nouveau contact », « Modifier » ou « Choisir un contact », Android propose Contacts. Rien ne quitte le téléphone : l'app n'a pas la permission Internet.

Permissions :
- contacts, en lecture et en écriture, et comptes pour savoir où les enregistrer ;
- journal d'appels, pour les appels récents de la fiche ;
- appels, pour le bouton Appeler ;
- notifications et démarrage du téléphone, pour les rappels d'anniversaire.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:contacts:assembleRelease
adb install -r apps/contacts/build/outputs/apk/release/contacts-release.apk
./gradlew :apps:contacts:testDebugUnitTest      # vCard, anniversaires, doublons, noms
```

## Onglets

- **Contacts** :
  - les favoris en tête, puis les contacts par lettre, avec une barre A-Z pour défiler vite ;
  - recherche par nom (sans accents, début des mots), par numéro ou par e-mail ;
  - **appui long** pour sélectionner : partager en .vcf, ajouter à un groupe, lier en un seul contact, supprimer ;
  - menu ⋮ : prochains anniversaires, doublons, import et export.
- **Groupes** :
  - les groupes avec leur nombre de contacts ;
  - toucher un groupe ouvre ses membres : ajouter, retirer (appui long), message à tout le groupe, partager, renommer, supprimer.
- **Réglages** :
  - tri par prénom ou par nom, et affichage « Prénom Nom » ou « Nom Prénom » ;
  - compte des nouveaux contacts ;
  - doublons, import et export ;
  - rappels d'anniversaire et leur heure.

## Fiche d'un contact

- Appeler, Message, Partager.
- Numéros : toucher appelle, la bulle envoie un message, l'appui long copie.
- E-mails, adresses, sites web : toucher copie.
- Dates, avec l'âge et le temps restant avant l'anniversaire.
- Groupes, note, appels récents et comptes où le contact est enregistré.
- L'étoile met le contact en favori.
- Menu ⋮ :
  - partager en texte ;
  - bloquer ;
  - délier les fiches liées ;
  - supprimer.

## Modification

Champs disponibles :
- prénom et nom, avec civilité, deuxième prénom, suffixe et surnom ;
- plusieurs numéros, e-mails, adresses, sites et dates, chacun avec son type : mobile, domicile, travail… ou un libellé personnalisé ;
- société et poste ;
- note ;
- groupes ;
- photo, prise ou choisie dans la galerie (directement dans la Galerie de la suite si elle est installée), puis recadrée en carré.

Les dates se tapent « 14/03/1985 », ou « 14/03 » sans année.

À la création, on choisit le compte. Le compte par défaut se règle dans Réglages.

## Comportements à connaître

- **Contacts de la carte SIM** : ils sont en lecture seule.
  - Ceux que le téléphone a importés portent une icône SIM.
  - Ceux qu'il n'a pas importés apparaissent en fin de liste, avec « Copier dans le téléphone ».
- **Doublons** : l'app repère les contacts qui ont le même numéro, le même e-mail ou le même nom. « Lier » les réunit en un seul contact, à la manière d'Android : rien n'est supprimé, et « Délier » les sépare à nouveau.
- **Bloquer** : la liste bloquée appartient à l'app de téléphone par défaut.
  - Si l'app Téléphone de la suite est installée, Contacts lui confie les numéros, avec une confirmation.
  - Sinon, Android renvoie les appels du contact directement vers la messagerie.
- **Anniversaires** :
  - une notification le jour même, à l'heure réglée (9 h par défaut), avec Appeler et Message ;
  - l'alarme est reprogrammée au redémarrage du téléphone.
- **Import et export .vcf** :
  - l'export est en vCard 3.0, avec les photos, les groupes et les favoris ;
  - l'import lit les versions 2.1, 3.0 et 4.0 (anciens téléphones, Google, iPhone) ;
  - ouvrir un fichier .vcf depuis une autre app propose aussi de l'importer.

## Organisation du code

| Dossier | Contenu |
|---|---|
| `data/` | lecture et écriture des contacts (`Repo`), comptes, vCard, anniversaires, doublons, SIM, réglages |
| `notif/` | rappel d'anniversaire (alarme quotidienne et notification) |
| `ui/` | onglets, fiche, modification, groupes, doublons, anniversaires, choix d'un contact |
