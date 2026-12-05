plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.lampe"
    defaultConfig {
        applicationId = "fr.lampe"
        versionName = "1.0"
    }
}

// Lampe : le flash par CameraManager, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    testImplementation(libs.junit)
}
