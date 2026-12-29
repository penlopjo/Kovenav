pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Sondeo L3a (T4.4): brouter-core en la build de debug sólo, para medir el router en el
        // dispositivo antes de integrarlo (tmp/sweeps/2026-12-29-router-en-dispositivo).
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "KoveNav"
include(":app")
