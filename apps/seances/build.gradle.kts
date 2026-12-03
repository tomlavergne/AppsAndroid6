plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.seances"
    defaultConfig {
        applicationId = "fr.seances"
        versionCode = 1
        versionName = "1.0"
    }
}

// Graphiques et calendrier dessinés à la main (ui/Charts.kt) : aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
