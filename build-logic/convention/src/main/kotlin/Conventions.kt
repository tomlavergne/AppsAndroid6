import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/** Socle commun de la suite : Android 6 minimum (API 23), dernier SDK, Java 17. */
object Suite {
    const val MIN_SDK = 23
    const val COMPILE_SDK = 36
    const val TARGET_SDK = 36
}

internal fun Project.configureAndroid(android: CommonExtension<*, *, *, *, *, *>) {
    android.compileSdk = Suite.COMPILE_SDK
    android.defaultConfig.minSdk = Suite.MIN_SDK
    android.defaultConfig.vectorDrawables.useSupportLibrary = true
    android.compileOptions.sourceCompatibility = JavaVersion.VERSION_17
    android.compileOptions.targetCompatibility = JavaVersion.VERSION_17
    extensions.configure<KotlinAndroidProjectExtension> {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
}

/**
 * App de la suite (`id("suite.android.application")`). Chaque app ne déclare plus que son
 * namespace, son applicationId, sa version et ce qui lui est propre.
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        pluginManager.apply("org.jetbrains.kotlin.android")
        extensions.configure<ApplicationExtension> {
            configureAndroid(this)
            defaultConfig.targetSdk = Suite.TARGET_SDK
            buildTypes.getByName("release") {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
                // Usage perso : signé avec la clé debug pour pouvoir l'installer directement.
                signingConfig = signingConfigs.getByName("debug")
            }
            buildFeatures {
                viewBinding = true
                buildConfig = true
            }
            // Apps en français uniquement : les traductions des bibliothèques ne sont pas embarquées.
            androidResources.localeFilters += listOf("fr")
        }
    }
}

/** Module partagé de la suite (`id("suite.android.library")`), par exemple core/ui. */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        pluginManager.apply("org.jetbrains.kotlin.android")
        extensions.configure<LibraryExtension> {
            configureAndroid(this)
        }
    }
}
