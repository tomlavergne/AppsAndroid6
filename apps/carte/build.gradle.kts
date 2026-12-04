plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.carte"
    defaultConfig {
        applicationId = "fr.carte"
        versionName = "1.0"
    }
    // MapLibre embarque un moteur natif par processeur : un APK par architecture, bibliothèques compressées.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }
    packaging {
        jniLibs { useLegacyPackaging = true }
    }
}

// Carte : core:map (carte classique osmdroid, stockage commun), MapLibre (carte vectorielle) et OkHttp
// (son client réseau). Le reste : Android.
dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:map"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    implementation(libs.maplibre)
    implementation(libs.okhttp)
    // TLS 1.3 avant Android 10 (le serveur d'itinéraires n'accepte plus TLS 1.2).
    implementation(libs.conscrypt)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
