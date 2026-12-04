plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.spotmarine"
    defaultConfig {
        applicationId = "fr.spotmarine"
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
    implementation(project(":core:map")) // carte classique (osmdroid) et stockage commun tenu par Carte
    implementation(libs.maplibre)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
