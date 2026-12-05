plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.agenda"
    defaultConfig {
        applicationId = "fr.agenda"
        versionName = "1.0"
    }
}

// Agenda : calendrier d'Android (CalendarContract), aucune bibliothèque en plus.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
