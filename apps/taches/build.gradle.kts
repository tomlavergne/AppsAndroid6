plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.taches"
    defaultConfig {
        applicationId = "fr.taches"
        versionName = "1.0"
    }
}

// Tâches : SQLite d'Android, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
