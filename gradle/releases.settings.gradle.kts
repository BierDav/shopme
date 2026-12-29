import java.io.File
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipInputStream

// Overdub's prereleases and Schmäh's SDK are Maven repositories in an archive on GitHub Releases, not on Maven
// Central. libs.versions.toml says which version, and the SHA-256 here pins its content: change both together.

/** The folder with the content of the archive at [url], downloaded once per computer. */
fun mavenRepository(url: String, sha256: String): File {
    val repository = gradle.gradleUserHomeDir.resolve("caches/shopme/$sha256")
    if (repository.isDirectory) return repository
    check(!gradle.startParameter.isOffline) { "Run Gradle online once to download $url" }
    val bytes = URI(url).toURL().openStream().use { it.readBytes() }
    val actual = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    check(actual == sha256) { "$url has the SHA-256 $actual, not $sha256" }
    repository.parentFile.mkdirs()
    val staging = Files.createTempDirectory(repository.parentFile.toPath(), "staging").toFile()
    try {
        if (url.endsWith(".zip")) unzip(bytes, staging) else untar(bytes, staging)
        // Another build can finish the same download first.
        check(staging.renameTo(repository) || repository.isDirectory) { "Cannot create $repository" }
    } finally {
        staging.deleteRecursively()
    }
    return repository
}

fun unzip(bytes: ByteArray, directory: File) =
    ZipInputStream(bytes.inputStream()).use { zip ->
        generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
            val file = directory.resolve(entry.name).normalize()
            check(file.startsWith(directory)) { "Unexpected path ${entry.name}" }
            file.parentFile.mkdirs()
            file.outputStream().use { zip.copyTo(it) }
        }
    }

fun untar(bytes: ByteArray, directory: File) {
    val tar = ProcessBuilder("tar", "-xzf", "-", "-C", directory.path).inheritIO()
        .redirectInput(ProcessBuilder.Redirect.PIPE).start()
    tar.outputStream.use { it.write(bytes) }
    check(tar.waitFor() == 0) { "tar failed" }
}

val versions = settingsDir.resolve("gradle/libs.versions.toml").readText()

fun version(name: String) =
    checkNotNull(Regex("(?m)^$name = \"(.+)\"$").find(versions)) { "libs.versions.toml has no $name" }.groupValues[1]

val overdub = version("overdub").let {
    mavenRepository(
        "https://github.com/BierDav/overdub/releases/download/v$it/overdub-maven-$it.zip",
        sha256 = "165528463c7583969e2b941462817ca721076e61c2b858c54c7794eb3fb157ec",
    )
}
val schmaeh = version("schmaeh").let {
    mavenRepository(
        "https://github.com/BierDav/schmaeh/releases/download/v$it/schmaeh-kotlin-maven.tgz",
        sha256 = "d1450c4aca2e17db115f5c2b1bc8342260d383c80b390a58b974aea752e51905",
    )
}

for (repositories in listOf(pluginManagement.repositories, dependencyResolutionManagement.repositories)) {
    repositories.exclusiveContent {
        forRepository { repositories.maven { url = overdub.toURI() } }
        filter { includeGroupByRegex("at[.]quickme[.]overdub([.].*)?") }
    }
    repositories.exclusiveContent {
        forRepository { repositories.maven { url = schmaeh.toURI() } }
        filter { includeGroup("io.github.bierdav.schmaeh") }
    }
}
