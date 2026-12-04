# Calcul

Calculatrice et conversion d'unités. App Android native en Kotlin, avec des vues XML et Material 3, à partir d'Android 6 (API 23). Le moteur de calcul est fait maison : aucune bibliothèque tierce, aucune permission.

## Compiler et installer

Depuis la racine du dépôt AndroidSuite :

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew :apps:calcul:assembleRelease
adb install -r apps/calcul/build/outputs/apk/release/calcul-release.apk
./gradlew :apps:calcul:testDebugUnitTest      # moteur, saisie, format, unités, historique
```

## Calcul

- **Résultat en direct** sous l'expression, avant d'appuyer sur « = ». Les parenthèses encore ouvertes sont affichées en gris et fermées d'office.
- Écriture à la française : virgule décimale, espaces entre les milliers. 12 chiffres significatifs (0,1 + 0,2 = 0,3), notation « 1,5E20 » pour les très grands ou très petits nombres.
- **Pourcentage façon calculette** : 100 + 20 % = 120, 100 − 20 % = 80, 100 × 20 % = 20, 50 % = 0,5.
- **Mémoire** : M+ et M− ajoutent ou retirent la valeur affichée, MR la reprend, MC l'efface. « M » s'affiche en haut quand elle est utilisée.
- **( )** : ouvre ou ferme une parenthèse selon ce qui précède. Un opérateur remplace le précédent, sauf « − » après ×, ÷ ou ^ (nombre négatif).
- ⌫ efface le dernier caractère (une fonction entière, comme « sin( »), un appui long efface tout.
- Appui long sur l'affichage : copier le résultat, ou coller un nombre.
- **Modes classique et scientifique** : le bouton en haut à droite passe de l'un à l'autre (« Scientifique » ou « Classique »). En paysage, le panneau scientifique est toujours visible. Il contient sin, cos, tan et leurs inverses (2nde), ln et eˣ, log et 10ˣ, √, x², xʸ, n!, π, e, parenthèses, Rép (dernier résultat), et la touche **DEG/RAD** pour les angles en degrés ou en radians. En degrés, les angles droits sont exacts (sin 180 = 0, tan 90 impossible).
- **Historique** (bouton en haut à gauche) : les 100 derniers calculs, sur toute la hauteur (le clavier se replie ; Retour ou le même bouton le rouvre). Toucher un résultat le reprend ; appui long pour le copier.
- L'expression en cours est retrouvée au lancement suivant.

## Conversion

Longueur, masse, température, volume, surface, vitesse, temps, données, pression, énergie, angle. On tape une valeur dans une unité ; toutes les autres unités de la catégorie s'affichent en dessous. Toucher une ligne la prend comme unité de départ ; appui long pour copier.

## Organisation

- `data/Engine.kt` : analyse et calcul des expressions (multiplication implicite, %, !, ², fonctions), Kotlin pur et testé.
- `data/Input.kt` : règles de saisie au clavier, testées.
- `data/Format.kt` : affichage des nombres, testé.
- `data/Units.kt` : unités du convertisseur, testées.
- `data/History.kt`, `data/Prefs.kt` : historique, mémoire, réglages.
- `ui/CalcFragment.kt`, `ui/ConvertFragment.kt` : les deux onglets, Calcul et Conversion. Le clavier a deux dispositions : `layout/fragment_calc.xml` (portrait) et `layout-land/fragment_calc.xml` (paysage).
