# Carte (`fr.carte`)

Carte OpenStreetMap plein écran, sans compte ni service Google.

```bash
./gradlew :apps:carte:assembleRelease   # un APK par processeur (moteur MapLibre natif)
```

| Partie | Comment |
|---|---|
| Carte classique (par défaut sur Android 7 et moins ou moins de 3 Go de mémoire) | osmdroid, fonds gris Esri « Canvas » (`core/map`) : rendus nets à la densité de l'écran jusqu'au zoom 15, tuiles toutes prêtes au 16, agrandies au-delà. Sans OpenGL : tourne sur les vieux téléphones |
| Carte vectorielle (menu ☰ → « Carte vectorielle ») | MapLibre (variante OpenGL ES) + tuiles vectorielles OpenFreeMap, style gris « positron » (clair) ou « dark » (sombre) selon le thème de la suite |
| Stockage commun | `share/TileStore` : chaque tuile (Esri ou OpenFreeMap) gardée une seule fois pour toute la suite, servie aux autres apps par `share/TileProvider` (`content://fr.carte.tiles`, permission signature de la suite). Cache 300 Mo, zones hors ligne épinglées. Prévisions s'en sert (`core/map` `SharedTiles`) |
| Position | `LocationManager` d'Android (GPS + réseau s'il existe), aucun service Google |
| Recherche d'adresses | Photon (Komoot), en ligne ; les lieux enregistrés sont proposés en premier |
| Itinéraires | OSRM, serveur FOSSGIS `routing.openstreetmap.de` (à pied, à vélo, en voiture), consignes rédigées en français par l'app |
| Trajets | Service au premier plan (notification « Trajet en cours », Pause / Terminer), écran éteint compris ; export GPX |
| Hors ligne | `share/Zones` : la zone affichée, dans le mode en cours. Classique : zooms 5 à 16, fond et noms, clair et sombre. Vectorielle : tuiles OpenFreeMap zooms 3 à 14 et les deux styles. Reprise au lancement suivant |

## Écran

- Carte plein écran ; recherche en haut (champ vide : lieux enregistrés) ; boutons « trajet » et « ma position ».
- Appui long sur la carte : un point, avec son adresse. Fiche : Itinéraire, Enregistrer (Favori, Maison, Travail), Partager (lien OpenStreetMap).
- Itinéraire : départ (ma position par défaut), jusqu'à 8 étapes, arrivée. Toucher une ligne puis la carte ou la recherche pour choisir le point ; appui long : monter, descendre, retirer ; ⇅ inverse le trajet. Pendant un itinéraire, la fiche d'un lieu propose « Ajouter à l'itinéraire ». Menu ☰ → « Itinéraire… » pour partir de zéro.
- Guidage (« Démarrer », sans voix) : prochaine consigne et sa distance en haut, temps et distance restants et heure d'arrivée en bas, carte qui suit la position, écran gardé allumé. Hors du tracé (3 positions de suite au-delà de 35 m à pied ou à vélo, 50 m en voiture, plus si le GPS est imprécis) : nouvel itinéraire vers les points restants, au plus toutes les 10 s. Le guidage ne tourne que Carte à l'écran (pas en arrière-plan).
- Menu ☰ : Lieux enregistrés, Trajets, Zones hors ligne, Télécharger cette zone, Carte vectorielle, Serveurs, À propos.
- Liens reçus : `geo:` (point, `?q=adresse`, `?q=lat,lon(Nom)`) et liens `openstreetmap.org`.

## Serveurs

Photon et le serveur OSRM de FOSSGIS sont gratuits, avec une règle d'usage raisonnable : bien pour tester,
pas pour des centaines de téléphones. Menu ☰ → Serveurs pour passer à un serveur à soi (Photon et OSRM
s'auto-hébergent). OpenFreeMap n'a pas de limite d'usage.

## Android 6

- Racines ISRG X1 / X2 ajoutées (`net/TrustBundle`) : les nouvelles racines Let's Encrypt (Root YR / YE) sont signées par elles.
- TLS 1.3 par Conscrypt (avant Android 10 seulement) : le serveur d'itinéraires n'accepte plus TLS 1.2. Les requêtes de l'app passent par OkHttp (`net/Http`), car HttpURLConnection d'Android 6 ne propose pas TLS 1.3 même avec Conscrypt.
- Pilote Adreno du Crosscall : la carte vectorielle (MapLibre, OpenGL) plante l'app (`dlfree` dans `eglSwapBuffers`
  du RenderThread). D'où la carte classique par défaut sur ces téléphones (`core/map` `MapMode`).

## Données

SQLite (`carte.db`) : `places`, `tracks`, `points`. Stockage de carte : `tiles.db` (`tiles`, `zones`) et `files/tiles/`. Rien ne quitte le téléphone sauf les recherches et les
itinéraires demandés (sans identifiant), et les tuiles de carte.
