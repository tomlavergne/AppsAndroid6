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
        // GeckoView (moteur de Firefox) pour le Navigateur : seulement les paquets de Mozilla
        maven("https://maven.mozilla.org/maven2") {
            content { includeGroupByRegex("org\\.mozilla\\..*") }
        }
    }
}
rootProject.name = "AndroidSuite"

// Modules partagés
include(":core:ui")
include(":core:crash")
include(":core:map")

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
include(":apps:notes")
include(":apps:taches")
include(":apps:agenda")
include(":apps:dictaphone")
include(":apps:fichiers")
include(":apps:lampe")
include(":apps:outils")
include(":apps:habitudes")
include(":apps:photo")
include(":apps:mail")
include(":apps:carte")
include(":apps:auth")
include(":apps:horloge")
include(":apps:navigateur")
