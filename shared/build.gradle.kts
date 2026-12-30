import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose)
    alias(libs.plugins.android.library)
    alias(libs.plugins.overdub)
    alias(libs.plugins.schmaeh)
}

overdub { release = "1.0" } // the version in the stores

compose.resources { packageOfResClass = "at.quickme.shopme.resources" }

schmaeh {
    baseUrl.set(providers.gradleProperty("schmaehUrl"))
    project = "shopme"
    packageName = "at.quickme.shopme.i18n"
}

kotlin {
    jvm()
    android {
        namespace = "at.quickme.shopme.shared"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
        androidResources.enable = true
        withDeviceTestBuilder { sourceSetTreeName = "test" }
            .configure { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    }
    iosTarget(iosArm64(), "aarch64-apple-ios")
    iosTarget(iosSimulatorArm64(), "aarch64-apple-ios-sim")

    sourceSets {
        commonMain.dependencies {
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.compose.foundation)
            implementation(libs.haze.blur)
            implementation(libs.compose.material3)
            implementation(libs.compose.resources)
            implementation(libs.compose.runtime)
            implementation(libs.compose.ui)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.navigation3.ui)
            implementation(libs.navigationevent.compose)
            implementation(libs.schmaeh.compose)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        androidMain.dependencies {
            implementation(libs.google.code.scanner)
            implementation(libs.sentry.replay)
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            implementation(libs.sentry.multiplatform)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.zxing.core)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.compose.ui.test)
        }
        named("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.test.core)
                implementation(libs.androidx.test.runner)
            }
        }
    }
}

val cargoHost =
    tasks.register<CargoBuild>("cargoHost") {
        crate = rootProject.layout.projectDirectory.dir("rust/shopme-store")
        library = "shopme_store"
        targets = listOf(hostTarget())
        crateType = CrateType.Dynamic
        output = layout.buildDirectory.dir("cargo/host")
    }

// Where NativeLibrary looks for it.
tasks.named<ProcessResources>("jvmProcessResources") { from(cargoHost) { into("native") } }

// Schmäh reads the English texts from here, so it belongs into every commit that changes them.
val schmaehCatalog =
    tasks.register<Copy>("schmaehCatalog") {
        from(tasks.named("generateSchmaehCatalog")) { include("catalog.json") }
        into("schmaeh")
    }

tasks.named("generateSchmaehCatalog") { finalizedBy(schmaehCatalog) }

/** The framework of the Xcode project, with the storage library for [rustTarget] inside. */
fun iosTarget(target: KotlinNativeTarget, rustTarget: String) {
    val cargo =
        tasks.register<CargoBuild>("cargo" + target.name.replaceFirstChar(Char::uppercase)) {
            crate = rootProject.layout.projectDirectory.dir("rust/shopme-store")
            library = "shopme_store"
            targets = listOf(rustTarget)
            crateType = CrateType.Static
            environment.put("IPHONEOS_DEPLOYMENT_TARGET", "16.0")
            output = layout.buildDirectory.dir("cargo/${target.name}")
        }
    target.compilations.named("main") {
        cinterops.create("rust") {
            definitionFile = layout.projectDirectory.file("src/nativeInterop/rust.def")
            includeDirs(rootProject.layout.projectDirectory.dir("rust/shopme-store/include"))
            extraOpts("-libraryPath", layout.buildDirectory.dir("cargo/${target.name}/$rustTarget").get().asFile.path)
        }
        tasks.named(cinterops.getByName("rust").interopProcessingTaskName) {
            inputs.files(cargo).withPropertyName("rustLibrary")
        }
    }
    target.binaries.framework {
        baseName = "KotlinModules"
        isStatic = true
    }
}

// For KeyboardFuzz: ./gradlew :shared:jvmTest -Dfuzz.runs=5000
tasks.withType<Test>().configureEach {
    maxParallelForks = 4
    for (name in listOf("fuzz.runs", "fuzz.seed")) {
        providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
    }
}
