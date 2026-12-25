// Overdub has no release yet: scripts/install-overdub.sh puts it into the local repository.
pluginManagement {
    repositories {
        mavenLocal { content { includeGroupByRegex("at\\.quickme\\.overdub.*") } }
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal { content { includeGroupByRegex("at\\.quickme\\.overdub.*") } }
        mavenCentral()
        google()
    }
}

rootProject.name = "shopme"

include(":androidApp", ":desktopApp", ":shared")
