plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.fichiers"
    defaultConfig {
        applicationId = "fr.fichiers"
        versionName = "1.0"
    }
}

// Fichiers : java.io.File et le MediaStore d'Android, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    implementation(libs.exifinterface)
    testImplementation(libs.junit)
}
