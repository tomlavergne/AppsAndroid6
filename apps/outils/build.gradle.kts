plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.outils"
    defaultConfig {
        applicationId = "fr.outils"
        versionName = "1.0"
    }
}

// Outils : capteurs, caméra (Camera2) et micro d'Android, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    testImplementation(libs.junit)
}
