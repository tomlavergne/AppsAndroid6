# Réglages

Les réglages communs à toute la suite.

- **Thème et couleur d'accent de toutes les apps.** C'est le seul endroit où ils se règlent : les apps n'ont plus ce réglage, et Épure prend la couleur choisie.
  - Par défaut : sombre et blanc.
  - Les valeurs sont publiées par `data/ThemeProvider.kt` (`content://fr.reglages.theme/theme`), protégé par la permission signature `fr.suite.permission.SUITE`.
  - Les apps les lisent avec `core/ui` → `SuiteTheme`. Une app déjà ouverte se met à jour quand on y revient.
- **Apps par défaut** : SMS → Messages, Téléphone, écran d'accueil → Épure. Chaque ligne ouvre l'écran de choix d'Android, et l'utilisateur confirme. À partir d'Android 10, c'est l'écran des apps par défaut.
- **Notifications** de chaque app de la suite.
- **Mises à jour et rapports de plantage** : ouvre les réglages du Store.
- **Paramètres d'Android**, pour tout le reste : Wi-Fi, son, affichage, sécurité…

## Pourquoi pas un remplacement des Paramètres d'Android
La plupart des réglages système exigent la clé de la plateforme du constructeur. Une app signée avec elle ne pourrait plus être mise à jour par le Store. Réglages s'ajoute donc aux Paramètres d'Android au lieu de les remplacer.

## Entrée dans les Paramètres d'Android
Deux `activity-alias` déclarent l'action `com.android.settings.action.EXTRA_SETTINGS` :
- l'une pour l'écran d'accueil (Android 8 et plus) ;
- l'autre pour la section « Appareil » (Android 6-7).

Android ne les affiche que pour une **app système**, c'est-à-dire Réglages placé dans `/system/priv-app` par l'intégrateur (`tools/store.py bundle`). Installé normalement, Réglages s'ouvre depuis Épure, où il remplace l'icône Paramètres.
