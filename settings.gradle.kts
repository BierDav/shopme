pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

apply(from = "gradle/releases.settings.gradle.kts")

rootProject.name = "shopme"

include(":androidApp", ":desktopApp", ":hotReload", ":shared")
