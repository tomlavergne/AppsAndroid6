plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.calcul"
    defaultConfig {
        applicationId = "fr.calcul"
        versionName = "1.0"
    }
}

// Calculatrice et convertisseur : moteur de calcul maison, aucune bibliothèque en plus.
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
