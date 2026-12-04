plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.horloge"
    defaultConfig {
        applicationId = "fr.horloge"
        versionName = "1.0"
    }
}

// Horloge, réveils, minuteur et chronomètre : uniquement les API d'Android, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
