plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.epure.launcher"
    defaultConfig {
        applicationId = "fr.epure.launcher"
        versionName = "1.0"
    }
}

dependencies {
    // Thème de la suite : Épure choisit le thème et la couleur de toutes les apps (SuiteTheme).
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
}
