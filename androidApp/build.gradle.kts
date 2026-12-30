plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "at.quickme.shopme"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildFeatures { buildConfig = true }
    defaultConfig {
        val dsn = providers.gradleProperty("shopmeAndroidDsn").orNull.orEmpty().trim()
        require(dsn.none { it == '"' || it == '\\' || it.isWhitespace() }) { "Invalid shopmeAndroidDsn" }
        buildConfigField("String", "SENTRY_DSN", "\"$dsn\"")
        applicationId = "at.quickme.shopme"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        // The storage library is built for these only, see cargoAndroid.
        ndk { abiFilters += "arm64-v8a" }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.compose.foundation)
    implementation(libs.androidx.appfunctions)
    ksp(libs.androidx.appfunctions.compiler)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.sentry.android)
    debugImplementation(libs.compose.ui.tooling)
    // Runs any code that `overdub dev` sends: never in a release.
    debugImplementation(project(":hotReload"))
}

val cargoAndroid =
    tasks.register<CargoBuild>("cargoAndroid") {
        crate = rootProject.layout.projectDirectory.dir("rust/shopme-store")
        library = "shopme_store"
        targets = listOf("aarch64-linux-android")
        crateType = CrateType.Dynamic
        androidMinSdk = 26
    }

androidComponents.onVariants {
    it.sources.jniLibs?.addGeneratedSourceDirectory(cargoAndroid, CargoBuild::output)
}
