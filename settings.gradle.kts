pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    val pluginVersion =
        file("gradle.properties")
            .readLines()
            .firstOrNull { it.startsWith("sentryPluginVersion=") }
            ?.substringAfter("=")
            ?.trim()
            ?: "6.24.0"
    plugins {
        id("com.android.application") version "8.7.3"
        id("org.jetbrains.kotlin.android") version "2.0.21"
        id("io.sentry.android.gradle") version pluginVersion
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "android-startup-reference"
include(":app")
