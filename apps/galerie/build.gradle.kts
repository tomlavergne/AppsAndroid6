plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.galerie"
    defaultConfig {
        applicationId = "fr.galerie"
        versionName = "1.0"
    }
}

// Photos et vidéos par le MediaStore d'Android ; vignettes, zoom et recadrage faits maison.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    implementation(libs.viewpager2)
    implementation(libs.exifinterface)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
