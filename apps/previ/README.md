# Prévisions — météo de spot (kite, wing, windsurf, surf)

App Android native en Kotlin, avec des vues XML et les composants Material 3. Elle tourne à partir d'Android 6 (API 23). Usage personnel.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:previ:assembleRelease   # un APK par processeur (moteur MapLibre natif)
adb install -r apps/previ/build/outputs/apk/release/previ-armeabi-v7a-release.apk   # 32 bits, ex. Crosscall (~6,2 Mo)
adb install -r apps/previ/build/outputs/apk/release/previ-arm64-v8a-release.apk     # 64 bits, ex. Fairphone (~6,7 Mo)
./gradlew :apps:previ:testDebugUnitTest          # marée, orientation vent/plage, alertes, parsing de la grille
```

Le build release est signé avec la clé debug, ce qui permet de l'installer directement.

## Données

| Donnée | Source |
|---|---|
| Vent, rafales, T°, pression, UV, ciel | Open-Meteo : ECMWF IFS 9 km, Météo-France AROME HD, NOAA GFS |
| Houle, T° de l'eau, hauteur d'eau (marée) | Open-Meteo Marine |
| Carte vectorielle (par défaut sur les téléphones récents) | MapLibre (variante OpenGL ES, Android 6 n'a pas Vulkan) + tuiles vectorielles OpenFreeMap, style « dark » |
| Carte classique (par défaut sur Android 7 et moins ou peu de mémoire ; réglage « Carte vectorielle ») | osmdroid + Esri Dark Gray Canvas rendu à la densité de l'écran (`core/map`) |
| Stockage des tuiles | Si l'app Carte est installée, tuiles lues dans son stockage commun (`fr.carte.tiles`) : gardées une seule fois pour toute la suite. Sinon, cache propre à l'app |

Aucune clé d'API n'est nécessaire.

**Marées :** l'app les calcule elle-même, sans réseau (`util/TideHarmonics.kt`, `util/Tides.kt`).
- Brest est calculé à partir de 26 composantes harmoniques. Elles ont été ajustées sur 5 ans d'observations horaires du marégraphe (UHSLC h822, 2021-2025).
- Chaque spot est rattaché au port le plus proche parmi 16 ports bretons, dans un rayon de 35 km. Le port applique ses décalages de PM/BM et sa conversion de hauteur.
- Ces corrections ont été calées sur les annuaires SHOM (maree.info) de la semaine du 30/11/2026.
- Le coefficient suit la convention SHOM (U = 3,05 m).
- Hors de cette zone, l'app utilise la hauteur d'eau du modèle Open-Meteo, affichée « ≈ ».
- `util/TideData.kt` est généré à partir de cette analyse.

**Limites :**
- Le calage des ports porte sur une seule semaine de mortes-eaux à mi-marées (coefficients 52 à 66). Aux grandes marées, l'écart peut être un peu plus grand.
- Ne pas utiliser pour la navigation.
- Le bandeau « vent fort / coup de vent » est une estimation du modèle. Ce n'est pas le BMS officiel.

## Onglets

- **Carte** : champ de vent / houle / T° / pluie, curseur temporel gradué.
- **Spot** : conditions et prévisions réunies. Le haut (cadran, houle, marée, températures, pression, courbe de marée) montre « Maintenant » ; toucher une heure du tableau des prévisions l'affiche à la place, le bouton « Maintenant » revient au direct.
- **Alertes** : fenêtres de session, vérification toutes les 3 h.
- **Réglages** : voir ci-dessous.

## Réglages

- **Apparence** : thème sombre (défaut), clair, ou « Système » (suit Android 10+ ; équivaut à clair avant). Palette claire dans `res/values/colors.xml`, sombre dans `res/values-night/colors.xml` ; la carte passe au fond clair (Esri Light Gray / OpenFreeMap positron).
- **Unités** : vent en kts, km/h, m/s ou Beaufort. Les données restent en nœuds (couleurs, seuils, alertes) ; seul l'affichage est converti (`util/Units.kt`).
- **Prévisions** (tableau de l'onglet Spot) : modèle par défaut, pas du tableau 1, 2 ou 3 h, masquer la nuit (6 h – 22 h).
- **Spots** : réordonner (poignée ≡), renommer, corriger l'orientation de la plage, imposer le port de référence des marées ou le modèle Open-Meteo, supprimer (`ui/settings/SpotsSheet.kt`, `SpotEditorSheet.kt`).
- **Données & carte** : carte vectorielle ou classique ; rafraîchissement automatique seulement en Wi-Fi (en données mobiles, le cache est utilisé, tirer vers le bas force la mise à jour) ; cache hors-ligne (taille, téléchargement 48 h, vidage) ; sources et version.

## Points techniques

- **Certificats sous Android 6** : les racines ISRG X1/X2 de Let's Encrypt sont embarquées dans `res/raw` et ajoutées au magasin système (`net/TrustBundle.kt`).
- **Hors-ligne d'abord** : chaque réponse JSON est stockée dans `filesDir/cache`. L'app affiche la dernière copie, rafraîchit si elle a plus d'une heure, et retombe sur le cache en cas d'échec réseau. Le bouton ⬇ des prévisions télécharge tous les favoris, ce qui donne environ 48 h d'autonomie.
- **Carte** : une grille d'au plus 120 points, adaptée à la zone visible, est chargée en une requête au pas de 3 h. Open-Meteo compte un appel par point (quota gratuit : 10 000 par jour et par IP) ; les données de mer ne sont donc chargées que pour les calques Houle et T°. Le champ est calculé dans `ui/map/FieldRenderer.kt`, partagé par les deux cartes (`MapFragment` pour osmdroid, `VectorMapFragment` pour MapLibre, base commune `BaseMapFragment`).
- **Alertes** : WorkManager vérifie toutes les 3 h, avec réseau requis et batterie non faible. Aucune localisation n'est utilisée.
