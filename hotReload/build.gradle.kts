import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

// Only debug builds may contain this module: it runs any code that `overdub dev` sends.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose) // puts the texts of `shared` into the iOS app
    alias(libs.plugins.android.library)
}

kotlin {
    android {
        namespace = "at.quickme.shopme.hotreload"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
    }
    iosTarget(iosArm64())
    iosTarget(iosSimulatorArm64())

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.ui)
            implementation(libs.overdub.dev)
        }
    }
}

/** Takes the place of the framework of `shared` in debug builds of the Xcode project. */
fun iosTarget(target: KotlinNativeTarget) =
    target.binaries.framework {
        baseName = "KotlinModules"
        isStatic = true
    }
