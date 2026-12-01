plugins {
    alias(libs.plugins.suite.library)
}

android {
    namespace = "fr.suite.core.ui"
}

dependencies {
    // Les apps qui utilisent ce module reçoivent aussi Material et AppCompat.
    api(libs.material)
    api(libs.appcompat)
}
