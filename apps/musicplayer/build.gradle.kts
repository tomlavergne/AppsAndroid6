plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.musique"
    defaultConfig {
        applicationId = "fr.musique"
        versionCode = 1
        versionName = "1.0"
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.recyclerview)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.documentfile)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
