plugins {
    alias(libs.plugins.suite.library)
}

android {
    namespace = "fr.suite.core.crash"
}

// Ajouté automatiquement à chaque app de la suite par le plugin suite.android.application.
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
