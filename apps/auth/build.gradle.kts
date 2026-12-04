plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.auth"
    defaultConfig {
        applicationId = "fr.auth"
        versionName = "1.0"
    }
}

// Authentificateur : ZXing (Apache 2.0, Java pur, hors ligne) pour lire et dessiner les QR codes.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    implementation(libs.zxing)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
