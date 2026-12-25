package at.quickme.shopme.build.rustios

import at.quickme.shopme.build.cargo.CrateType
import at.quickme.shopme.build.cargo.cargoBuild
import at.quickme.shopme.build.cargo.copyIfChanged
import org.jetbrains.amper.plugins.Configurable
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

@Configurable
interface RustIosSettings {
    /** The Rust crate, relative to the project root. */
    val crate: String get() = "rust/shopme-store"

    /** The crate's library name (`[lib] name`, dashes as underscores). */
    val library: String get() = "shopme_store"

    /** The C header declaring the library's exported functions, relative to the crate. */
    val header: String get() = "include/shopme_store.h"

    /** The Kotlin package cinterop generates the bindings into. */
    val packageName: String get() = "at.quickme.shopme.storage.rust"

    /** IPHONEOS_DEPLOYMENT_TARGET for the Rust and C code. */
    val deploymentTarget: String get() = "16.0"
}

/** Kotlin/Native target name → Rust target triple. */
private val TARGETS = mapOf(
    "ios_arm64" to "aarch64-apple-ios",
    "ios_simulator_arm64" to "aarch64-apple-ios-sim",
)

@TaskAction
fun buildIosLibraries(
    @Input crateDir: Path,
    // A string, not a path: cargo's cache is neither an input nor an output of the task.
    cargoTargetDir: String,
    library: String,
    // Relative to crateDir: task paths must not nest, and crateDir is already an input.
    header: String,
    packageName: String,
    deploymentTarget: String,
    @Output libraryDir: Path,
    @Output defFile: Path,
) {
    val headerFile = crateDir.resolve(header)
    val includeDir = libraryDir / "include"
    copyIfChanged(headerFile, includeDir / headerFile.name)
    val libraryPaths = TARGETS.map { (konanTarget, rustTarget) ->
        val artifact = cargoBuild(
            crateDir, Path.of(cargoTargetDir), rustTarget, CrateType.Static, library,
            mapOf("IPHONEOS_DEPLOYMENT_TARGET" to deploymentTarget),
        )
        val directory = libraryDir / rustTarget
        copyIfChanged(artifact, directory / artifact.name)
        konanTarget to directory
    }
    // Embedded in the cinterop klib (`staticLibraries`): the app links the Kotlin framework
    // statically, and `linkerOpts` only reach binaries Kotlin/Native links itself, so the archive
    // has to travel inside the framework.
    val definition = buildString {
        appendLine("package = $packageName")
        appendLine("headers = ${headerFile.name}")
        appendLine("headerFilter = ${headerFile.name}")
        appendLine("compilerOpts = -I$includeDir")
        appendLine("staticLibraries = lib$library.a")
        for ((konanTarget, directory) in libraryPaths) {
            appendLine("libraryPaths.$konanTarget = $directory")
        }
        // What the Rust standard library, iroh and SQLite need from the system. Only reaches
        // binaries Kotlin/Native links; the iOS app (static framework) repeats these as
        // OTHER_LDFLAGS in its Xcode project.
        appendLine(
            "linkerOpts = -framework Network -framework Security -framework SystemConfiguration " +
                "-framework CoreFoundation -lresolv -lc++",
        )
    }
    defFile.parent.createDirectories()
    if (!defFile.exists() || defFile.readText() != definition) defFile.writeText(definition)
}
