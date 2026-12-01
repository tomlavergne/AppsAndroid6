plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.lecture"
    defaultConfig {
        applicationId = "fr.lecture"
        versionCode = 1
        versionName = "1.0"
    }
}

// Aucune bibliothèque EPUB : le ZIP, l'OPF et le XHTML sont lus par du code maison (epub/),
// le rendu passe par le WebView du système.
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
