plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.photo"
    defaultConfig {
        applicationId = "fr.photo"
        versionName = "1.0"
    }
}

// Photo : CameraX (androidx) pour la caméra, ZXing pour les QR codes (comme Authentificateur).
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.view)
    implementation(libs.zxing)
    implementation(libs.exifinterface)
    testImplementation(libs.junit)
}
