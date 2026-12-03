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
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
}
