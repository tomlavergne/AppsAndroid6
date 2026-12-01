// Les plugins sont chargés une seule fois ici ; chaque module applique un plugin maison de build-logic/.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
}
