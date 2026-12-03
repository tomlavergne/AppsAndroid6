plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.reglages"
    defaultConfig {
        applicationId = "fr.reglages"
        versionName = "1.0"
    }
}

// Réglages de la suite : thème commun (publié aux autres apps par ThemeProvider), apps par défaut,
// notifications, mises à jour. Aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime)
    testImplementation(libs.junit)
}
