plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.habitudes"
    defaultConfig {
        applicationId = "fr.habitudes"
        versionName = "1.0"
    }
}

// Habitudes : SQLite d'Android, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
