import java.util.Properties

plugins {
    alias(libs.plugins.suite.application)
}

// Identifiants OAuth (Gmail, Outlook), hors du dépôt : local.properties à la racine.
//   mail.google.clientId=1234-abcd.apps.googleusercontent.com
//   mail.microsoft.clientId=00000000-0000-0000-0000-000000000000
// Sans eux, les boutons « Se connecter avec Google / Microsoft » n'apparaissent pas : Gmail et
// Outlook passent alors par un mot de passe d'application. Marche à suivre dans le README.
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val googleId = local.getProperty("mail.google.clientId", "")
val microsoftId = local.getProperty("mail.microsoft.clientId", "")
// Google n'accepte, pour une app Android, que le schéma « identifiant client à l'envers ».
val googleScheme = if (googleId.isNotEmpty()) "com.googleusercontent.apps." + googleId.removeSuffix(".apps.googleusercontent.com") else "fr.mail.google"

android {
    namespace = "fr.mail"
    defaultConfig {
        applicationId = "fr.mail"
        versionName = "1.0"
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleId\"")
        buildConfigField("String", "GOOGLE_SCHEME", "\"$googleScheme\"")
        buildConfigField("String", "MICROSOFT_CLIENT_ID", "\"$microsoftId\"")
        manifestPlaceholders["googleScheme"] = googleScheme
    }
}

// IMAP et SMTP écrits à la main (net/), MIME aussi (mime/) : aucune bibliothèque de mail.
// WorkManager pour la relève périodique et les envois (différés, annulables).
dependencies {
    implementation(project(":core:ui"))
    implementation(libs.material)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.recyclerview)
    implementation(libs.swiperefresh)
    implementation(libs.work)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
