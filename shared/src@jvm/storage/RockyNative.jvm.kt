package at.quickme.shopme.storage

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal actual fun rockyCall(request: String): String = RockyNative.call(request)

/** The JNI binding: rust/shopme-store exports `Java_at_quickme_shopme_storage_RockyNative_call`. */
internal object RockyNative {
    init {
        NativeLibrary.load("shopme_store")
    }

    @JvmStatic
    external fun call(request: String): String
}

/**
 * Loads a JNI library that the rust-jvm plugin bundled as the resource
 * `native/<rust target>/<file>`. It is copied to a content-addressed file in the temp directory
 * first, since the JVM can only load libraries from the file system. `-Dshopme.native.library`
 * points at a library file directly instead.
 */
private object NativeLibrary {
    fun load(name: String) {
        System.getProperty("shopme.native.library")?.let { return System.load(it) }
        val file = System.mapLibraryName(name)
        val resource = "native/${hostTarget()}/$file"
        val bytes = RockyNative::class.java.classLoader.getResourceAsStream(resource)?.use { it.readBytes() }
            ?: throw UnsatisfiedLinkError("$resource is not on the classpath; is the rust-jvm plugin enabled?")
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .take(8).joinToString("") { "%02x".format(it) }
        val directory = Path.of(System.getProperty("java.io.tmpdir"), "shopme-native", hash)
        val target = directory.resolve(file)
        if (!Files.exists(target) || Files.size(target) != bytes.size.toLong()) {
            Files.createDirectories(directory)
            val temporary = Files.createTempFile(directory, name, ".tmp")
            Files.write(temporary, bytes)
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
        System.load(target.toAbsolutePath().toString())
    }

    /** Same naming as the build side (cargo-support's hostTarget). */
    private fun hostTarget(): String {
        val os = System.getProperty("os.name").lowercase()
        val arch = when (val arch = System.getProperty("os.arch").lowercase()) {
            "aarch64", "arm64" -> "aarch64"
            "amd64", "x86_64" -> "x86_64"
            else -> throw UnsatisfiedLinkError("unsupported architecture $arch")
        }
        val target = when {
            os.contains("mac") -> "$arch-apple-darwin"
            os.contains("linux") -> "$arch-unknown-linux-gnu"
            os.contains("windows") -> "$arch-pc-windows-msvc"
            else -> throw UnsatisfiedLinkError("unsupported OS $os")
        }
        if (target !in SUPPORTED) throw UnsatisfiedLinkError("shopme does not support $target")
        return target
    }

    /** No Intel macOS, no Windows on ARM. */
    private val SUPPORTED = setOf(
        "aarch64-apple-darwin",
        "x86_64-pc-windows-msvc",
        "x86_64-unknown-linux-gnu",
        "aarch64-unknown-linux-gnu",
    )
}
