pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "AndroidSuite"

// Modules partagés
include(":core:ui")
include(":core:crash")

// Apps
include(":apps:launcher")
include(":apps:previ")
include(":apps:musicplayer")
include(":apps:reader")
include(":apps:seances")
include(":apps:messages")
include(":apps:phone")
include(":apps:contacts")
include(":apps:store")
include(":apps:reglages")
include(":apps:galerie")
include(":apps:calcul")
include(":apps:horloge")
