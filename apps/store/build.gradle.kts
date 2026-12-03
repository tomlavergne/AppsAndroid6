plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.store"
    defaultConfig {
        applicationId = "fr.store"
        versionName = "1.0"
        // Catalogue par défaut ; modifiable dans les réglages (mode avancé).
        buildConfigField("String", "CATALOG_URL", "\"https://raw.githubusercontent.com/tomlavergne/suite-store/main/index.json\"")
    }
}

// Catalogue en JSON (org.json d'Android), téléchargements par HttpURLConnection, installation par
// PackageInstaller : aucune bibliothèque réseau. WorkManager pour la vérification quotidienne.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    implementation(libs.swiperefresh)
    implementation(libs.work)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
