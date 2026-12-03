plugins {
    alias(libs.plugins.suite.application)
}

android {
    namespace = "fr.messages"
    defaultConfig {
        applicationId = "fr.messages"
        versionCode = 1
        versionName = "1.0"
    }
}

// SMS par SmsManager, MMS par un encodeur/décodeur PDU écrit à la main (mms/Pdu*.kt) : aucune
// bibliothèque en plus. WorkManager pour les envois programmés.
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.fragment.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    implementation(libs.work)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
