import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.GradleException
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import java.io.File
import java.util.Properties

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
 * Clé de production de la suite, hors du dépôt : `~/.android-suite/signing.properties`
 * (storeFile, storePassword, keyAlias, keyPassword), ou le chemin donné par `SUITE_SIGNING`.
 * Toutes les apps doivent être signées avec elle : c'est ce qui permet au Store de les mettre à jour.
 */
internal fun signingProperties(): Properties? {
    val path = System.getenv("SUITE_SIGNING") ?: "${System.getProperty("user.home")}/.android-suite/signing.properties"
    val file = File(path)
    if (!file.isFile) return null
    return Properties().apply { file.inputStream().use { load(it) } }
}

/** versionCode = nombre de commits : il augmente à chaque version publiée, pour toutes les apps. */
internal fun Project.gitOutput(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args); isIgnoreExitValue = true }
        .standardOutput.asText.get().trim().ifEmpty { null }
}.getOrNull()

/**
 * App de la suite (`id("suite.android.application")`). Chaque app ne déclare plus que son
 * namespace, son applicationId, sa version et ce qui lui est propre.
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        pluginManager.apply("org.jetbrains.kotlin.android")
        val signing = signingProperties()
        val code = gitOutput("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
        val hash = gitOutput("rev-parse", "--short", "HEAD")
        extensions.configure<ApplicationExtension> {
            configureAndroid(this)
            defaultConfig.versionCode = code
            defaultConfig.targetSdk = Suite.TARGET_SDK
            buildTypes.getByName("release") {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
                signingConfig = signing?.let { p ->
                    signingConfigs.create("suite") {
                        storeFile = File(p.getProperty("storeFile"))
                        storePassword = p.getProperty("storePassword")
                        keyAlias = p.getProperty("keyAlias")
                        keyPassword = p.getProperty("keyPassword")
                    }
                }
            }
            buildFeatures {
                viewBinding = true
                buildConfig = true
            }
            // Apps en français uniquement : les traductions des bibliothèques ne sont pas embarquées.
            androidResources.localeFilters += listOf("fr")
        }
        // Rapports de plantage (core/crash) dans toutes les apps, sans rien à écrire dans l'app.
        dependencies.add("implementation", dependencies.project(mapOf("path" to ":core:crash")))
        extensions.configure<ApplicationAndroidComponentsExtension> {
            onVariants { variant ->
                variant.outputs.forEach { out ->
                    out.versionCode.set(code)
                    val name = out.versionName.orNull
                    if (hash != null && name != null) out.versionName.set("$name ($hash)")
                }
            }
        }
        // Jamais d'APK release mal signé : sans la clé de production, la build échoue.
        if (signing == null) tasks.configureEach {
            if (name == "packageRelease" || name == "packageReleaseBundle") doFirst {
                throw GradleException(
                    "Clé de production introuvable (~/.android-suite/signing.properties ou SUITE_SIGNING) : " +
                        "impossible de construire une version release.",
                )
            }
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
