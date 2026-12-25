package at.quickme.shopme.build.rustjvm

import at.quickme.shopme.build.cargo.CrateType
import at.quickme.shopme.build.cargo.cargoBuild
import at.quickme.shopme.build.cargo.copyIfChanged
import at.quickme.shopme.build.cargo.hostTarget
import org.jetbrains.amper.plugins.Configurable
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.div
import kotlin.io.path.name

@Configurable
interface RustSettings {
    /** The Rust crate, relative to the project root. */
    val crate: String get() = "rust/shopme-store"

    /** The crate's library name (`[lib] name`, dashes as underscores). */
    val library: String get() = "shopme_store"
}

/**
 * Builds [library] as a dynamic library for the build machine and places it at
 * `native/<rust target>/<file>` in [resourceDir], where the runtime loader looks for it.
 */
@TaskAction
fun bundleHostLibrary(
    @Input crateDir: Path,
    // A string, not a path: cargo's cache is neither an input nor an output of the task.
    cargoTargetDir: String,
    library: String,
    @Output resourceDir: Path,
) {
    val target = hostTarget()
    val artifact = cargoBuild(crateDir, Path.of(cargoTargetDir), target, CrateType.Dynamic, library)
    copyIfChanged(artifact, resourceDir / "native" / target / artifact.name)
}
