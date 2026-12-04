import com.android.build.api.variant.ApplicationAndroidComponentsExtension

plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.navigateur"
    defaultConfig {
        applicationId = "fr.navigateur"
        versionName = "1.0"
    }
    // Deux versions du moteur : Mozilla ne publie plus GeckoView pour Android 6-7 depuis la version 144.
    flavorDimensions += "engine"
    productFlavors {
        create("legacy") {
            dimension = "engine"
            minSdk = 23
        }
        create("current") {
            dimension = "engine"
            minSdk = 26
        }
    }
    // Le moteur est natif : un APK par processeur.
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
    // Les extensions intégrées (uBlock Origin, mode lecture) restent telles quelles dans l'APK.
    androidResources {
        noCompress += listOf("xpi")
    }
}

/**
 * versionCode de « current » = celui de la suite + 1 000 000 : un téléphone Android 8+ reçoit toujours la version
 * à jour du moteur, un Android 6-7 ne voit que « legacy » (minSdk 26 trop haut pour lui).
 */
extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants { variant ->
        if (variant.productFlavors.any { it.second == "current" }) {
            variant.outputs.forEach { out -> out.versionCode.set(out.versionCode.get() + 1_000_000) }
        }
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    "legacyImplementation"(libs.geckoview.legacy)
    "currentImplementation"(libs.geckoview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
