package at.quickme.shopme.build.cargo

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.Path
import kotlin.io.path.absolute
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isExecutable
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readBytes

/** What `cargo rustc --crate-type` produces. */
enum class CrateType(val cargoName: String) { Dynamic("cdylib"), Static("staticlib") }

/**
 * Runs `cargo rustc` for one [target] in [crateDir] and returns the produced library.
 *
 * Builds are `--release --locked`: the lockfile holds pins that cross-compiling relies on.
 * [targetDir] is cargo's own cache, shared by every target and plugin, so rebuilding after a
 * Kotlin-only change costs a no-op cargo check.
 */
fun cargoBuild(
    crateDir: Path,
    targetDir: Path,
    target: String,
    crateType: CrateType,
    library: String,
    environment: Map<String, String> = emptyMap(),
): Path {
    val cargo = findCargo()
    val command = listOf(
        cargo.toString(), "rustc", "--release", "--locked", "--lib",
        "--crate-type", crateType.cargoName,
        "--target", target,
    )
    println("cargo: building $library for $target (${crateType.cargoName})")
    val process = ProcessBuilder(command)
        .directory(crateDir.toFile())
        .redirectErrorStream(true)
        .apply {
            val env = environment()
            // An Xcode build phase exports its own SDK and toolchain settings. They are meant for
            // the iOS app, and would make cargo's host build scripts link against the iOS SDK.
            XCODE_VARIABLES.forEach(env::remove)
            env["CARGO_TARGET_DIR"] = targetDir.absolute().toString()
            env["PATH"] = listOfNotNull(cargo.parent?.toString(), env["PATH"]).joinToString(java.io.File.pathSeparator)
            env.putAll(environment)
        }
        .start()
    process.inputStream.bufferedReader().useLines { lines -> lines.forEach { println("cargo: $it") } }
    if (!process.waitFor(2, TimeUnit.HOURS)) {
        process.destroyForcibly()
        error("cargo timed out building $library for $target")
    }
    check(process.exitValue() == 0) { "cargo failed (exit ${process.exitValue()}) building $library for $target" }
    val file = when (crateType) {
        CrateType.Static -> if (target.contains("windows-msvc")) "$library.lib" else "lib$library.a"
        CrateType.Dynamic -> when {
            target.contains("apple") -> "lib$library.dylib"
            target.contains("windows") -> "$library.dll"
            else -> "lib$library.so"
        }
    }
    val artifact = targetDir / target / "release" / file
    check(artifact.exists()) { "cargo succeeded but $artifact is missing" }
    return artifact
}

/** Copies [source] to [destination] unless it already holds the same bytes (keeps mtimes stable). */
fun copyIfChanged(source: Path, destination: Path) {
    if (destination.exists() && destination.readBytes().contentEquals(source.readBytes())) return
    destination.parent?.createDirectories()
    source.copyTo(destination, overwrite = true)
}

private val XCODE_VARIABLES = listOf(
    "SDKROOT", "SDK_DIR", "SDK_NAME", "PLATFORM_NAME", "PLATFORM_DIR", "ARCHS", "CURRENT_ARCH",
    "LIBRARY_PATH", "CPATH", "LD", "CC", "CXX", "CFLAGS", "CXXFLAGS", "LDFLAGS",
    "IPHONEOS_DEPLOYMENT_TARGET", "MACOSX_DEPLOYMENT_TARGET", "TOOLCHAINS", "RUSTC_WRAPPER",
)

/** cargo from PATH, or from the usual install locations GUI-launched builds (Xcode) don't see. */
fun findCargo(): Path {
    val home = System.getProperty("user.home")
    val candidates = buildList {
        System.getenv("CARGO")?.let { add(Path(it)) }
        System.getenv("CARGO_HOME")?.let { add(Path(it, "bin", "cargo")) }
        System.getenv("PATH")?.split(java.io.File.pathSeparator)?.forEach { add(Path(it, "cargo")) }
        add(Path(home, ".cargo", "bin", "cargo"))
        add(Path("/opt/homebrew/bin/cargo"))
        add(Path("/usr/local/bin/cargo"))
    }
    return candidates.firstOrNull { it.exists() && it.isExecutable() }
        ?: error("cargo not found; install Rust from https://rustup.rs")
}

/** The Rust target triple of the machine running the build. */
fun hostTarget(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = when (val arch = System.getProperty("os.arch").lowercase()) {
        "aarch64", "arm64" -> "aarch64"
        "amd64", "x86_64" -> "x86_64"
        else -> error("unsupported host architecture $arch")
    }
    val target = when {
        os.contains("mac") -> "$arch-apple-darwin"
        os.contains("linux") -> "$arch-unknown-linux-gnu"
        os.contains("windows") -> "$arch-pc-windows-msvc"
        else -> error("unsupported host OS $os")
    }
    check(target in DESKTOP_TARGETS) { "unsupported desktop host $target; supported: $DESKTOP_TARGETS" }
    return target
}

/** The desktop hosts shopme supports: no Intel macOS, no Windows on ARM. */
val DESKTOP_TARGETS = setOf(
    "aarch64-apple-darwin",
    "x86_64-pc-windows-msvc",
    "x86_64-unknown-linux-gnu",
    "aarch64-unknown-linux-gnu",
)

/**
 * The newest NDK: [configured] if given, else `ANDROID_NDK_HOME`/`ANDROID_NDK_ROOT`, else the
 * `ndk` directory of `ANDROID_HOME`/`ANDROID_SDK_ROOT` or the default SDK location.
 */
fun findNdk(configured: String?): Path {
    configured?.takeIf { it.isNotBlank() }?.let { return Path(it) }
    listOf("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT").firstNotNullOfOrNull(System::getenv)
        ?.let { return Path(it) }
    val home = System.getProperty("user.home")
    val sdks = listOfNotNull(
        System.getenv("ANDROID_HOME"),
        System.getenv("ANDROID_SDK_ROOT"),
        "$home/Library/Android/sdk",
        "$home/Android/Sdk",
    ).map(::Path)
    return sdks.asSequence()
        .map { it / "ndk" }
        .filter { it.isDirectory() }
        .flatMap { it.listDirectoryEntries().filter(Path::isDirectory) }
        .maxWithOrNull(compareBy<Path>({ version(it.name, 0) }, { version(it.name, 1) }, { version(it.name, 2) }))
        ?: error("Android NDK not found; install it with the SDK manager or set ANDROID_NDK_HOME")
}

/** Part [index] of a dotted version such as `29.0.14206865`. */
private fun version(name: String, index: Int): Int = name.split('.').getOrNull(index)?.toIntOrNull() ?: 0

/** Cargo/cc environment that cross-compiles for an Android [target] with the NDK's clang. */
fun androidEnvironment(ndk: Path, target: String, minSdk: Int): Map<String, String> {
    val os = System.getProperty("os.name").lowercase()
    // The NDK ships x86_64 host tools only (they run under Rosetta on Apple silicon).
    val host = when {
        os.contains("mac") -> "darwin-x86_64"
        os.contains("windows") -> "windows-x86_64"
        else -> "linux-x86_64"
    }
    val bin = ndk / "toolchains" / "llvm" / "prebuilt" / host / "bin"
    val suffix = if (os.contains("windows")) ".cmd" else ""
    val clangTarget = if (target.startsWith("armv7")) "armv7a-linux-androideabi" else target
    val clang = bin / "$clangTarget$minSdk-clang$suffix"
    val clangxx = bin / "$clangTarget$minSdk-clang++$suffix"
    check(clang.exists()) { "$clang is missing; is the NDK at $ndk complete?" }
    val key = target.replace('-', '_')
    return mapOf(
        "CC_$key" to clang.toString(),
        "CXX_$key" to clangxx.toString(),
        "AR_$key" to (bin / "llvm-ar").toString(),
        "CARGO_TARGET_${key.uppercase()}_LINKER" to clang.toString(),
    )
}

/** The Android ABI directory name of a Rust target. */
fun androidAbi(target: String): String = when (target) {
    "aarch64-linux-android" -> "arm64-v8a"
    "x86_64-linux-android" -> "x86_64"
    "armv7-linux-androideabi" -> "armeabi-v7a"
    "i686-linux-android" -> "x86"
    else -> error("unknown Android target $target")
}
