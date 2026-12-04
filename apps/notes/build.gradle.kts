plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.notes"
    defaultConfig {
        applicationId = "fr.notes"
        versionName = "1.0"
    }
}

// Notes : SQLite d'Android, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
