import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileTree
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** Builds a Rust library and puts it into a folder for each target, on Android for each ABI. */
@DisableCachingByDefault(because = "cargo has a cache of its own")
abstract class CargoBuild @Inject constructor(objects: ObjectFactory) : DefaultTask() {
    @get:Internal abstract val crate: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val sources: ConfigurableFileTree =
        objects.fileTree().from(crate).apply { include("src/**", "Cargo.toml", "Cargo.lock") }

    /** `[lib] name` in Cargo.toml, with underscores. */
    @get:Input abstract val library: Property<String>

    @get:Input abstract val targets: ListProperty<String>

    @get:Input abstract val crateType: Property<CrateType>

    @get:Input abstract val environment: MapProperty<String, String>

    /** Only for Android: at most the minSdk of the app. */
    @get:Input @get:Optional abstract val androidMinSdk: Property<Int>

    @get:OutputDirectory abstract val output: DirectoryProperty

    @get:Inject abstract val files: FileSystemOperations

    @TaskAction
    fun build() {
        val minSdk = androidMinSdk.orNull
        val libraries =
            targets.get().associate { target ->
                val android =
                    if (minSdk == null) emptyMap() else androidEnvironment(findNdk(null), target, minSdk)
                val folder = if (minSdk == null) target else androidAbi(target)
                folder to
                    cargoBuild(
                        crate.get().asFile.toPath(),
                        target,
                        crateType.get(),
                        library.get(),
                        environment.get() + android,
                    )
            }
        files.sync {
            into(output)
            for ((folder, file) in libraries) from(file) { into(folder) }
        }
    }
}
