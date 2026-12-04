# Les règles livrées avec GeckoView ne suffisent pas : sans celle-ci, le moteur plante au démarrage
# (SIGSEGV dans le thread « launcher » juste après JNI_READY, vu sur Android 6 avec GeckoView 143).
# Le code natif retrouve par leur nom des classes Java qui ne portent pas d'annotation : on garde tout le moteur.
-keep class org.mozilla.** { *; }

# snakeyaml (dépendance de GeckoView 143) cite java.beans, absent d'Android et jamais utilisé par le moteur sur téléphone.
-dontwarn java.beans.**

# Annotations de compilation citées par l'ExoPlayer embarqué, absentes à l'exécution.
-dontwarn kotlin.annotations.jvm.**
