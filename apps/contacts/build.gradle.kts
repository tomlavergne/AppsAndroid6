plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.contacts"
    defaultConfig {
        applicationId = "fr.contacts"
        versionCode = 1
        versionName = "1.0"
    }
}

// Contacts par le fournisseur d’Android (ContactsContract) : aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
