plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.dictaphone"
    defaultConfig {
        applicationId = "fr.dictaphone"
        versionName = "1.0"
    }
}

// Dictaphone : enregistrement AAC par MediaCodec, aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
}
