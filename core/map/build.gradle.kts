plugins {
    alias(libs.plugins.suite.library)
}

android {
    namespace = "fr.suite.core.map"
}

// Carte partagée de la suite : fond Esri (osmdroid), stockage commun tenu par l'app Carte, mode par défaut.
dependencies {
    api(libs.osmdroid)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}
