package com.shroudlabs.shroud.engine.libraries

import io.ktor.client.HttpClient
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The shared download cache (`<root>/maven`) plus the per-project list of jars. */
internal class LibraryStore(root: File, client: HttpClient) {
    private val repository = MavenRepository(File(root, "maven"), client)
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun prepare(declared: List<DeclaredLibrary>, platform: PlatformManifest, manifestFile: File, offline: Boolean): LibrarySetup {
        val outside = declared.filter { platform.match(it.group, it.module, it.version) == PlatformMatch.NotInPlatform }
        if (outside.isEmpty()) return LibrarySetup.Ready(emptyList())
        val key = key(declared, platform)
        readManifest(manifestFile)?.takeIf { it.key == key }?.jars?.map(::File)?.takeIf { jars -> jars.all { it.isFile } }
            ?.let { return LibrarySetup.Ready(it) }
        return lock.withLock {
            try {
                download(declared, platform, offline).also { setup ->
                    if (setup is LibrarySetup.Ready) writeManifest(manifestFile, LibraryManifest(key, setup.jars.map { it.path }))
                }
            } catch (e: LibraryDownloadException) {
                LibrarySetup.DownloadFailed(e.message.orEmpty())
            }
        }
    }

    private suspend fun download(declared: List<DeclaredLibrary>, platform: PlatformManifest, offline: Boolean): LibrarySetup {
        val resolution = LibraryResolver(repository, platform, offline).resolve(declared)
        if (resolution.problems.isNotEmpty()) return LibrarySetup.Blocked(resolution.problems)
        val problems = mutableListOf<LibraryProblem>()
        val jars = mutableListOf<File>()
        for (library in resolution.libraries) {
            val name = "${library.coordinate}:${library.version}"
            for (file in library.files) {
                val local = repository.fetch(file, offline)
                when {
                    local == null -> problems += LibraryProblem.NotFound(name)
                    local.extension == "jar" -> jars += local
                    local.extension == "aar" -> extractAar(local)?.let(jars::addAll) ?: run { problems += LibraryProblem.NativeCode(name) }
                }
            }
        }
        return if (problems.isEmpty()) LibrarySetup.Ready(jars) else LibrarySetup.Blocked(problems)
    }

    /** `classes.jar` and the `libs` jars of an AAR, extracted once next to it; null when it ships `.so` files. */
    private fun extractAar(aar: File): List<File>? {
        val dir = File(aar.parentFile, "${aar.nameWithoutExtension}-aar")
        val done = File(dir, DONE)
        if (!done.isFile) {
            val tmp = File(aar.parentFile, "${dir.name}.tmp").apply { deleteRecursively(); mkdirs() }
            var native = false
            ZipFile(aar).use { zip ->
                var extraJars = 0
                for (entry in zip.entries()) {
                    val name = entry.name
                    val target = when {
                        entry.isDirectory -> null
                        name.startsWith("jni/") && name.endsWith(".so") -> null.also { native = true }
                        name == "classes.jar" -> CLASSES
                        name.startsWith("libs/") && name.endsWith(".jar") -> "libs-${extraJars++}.jar"
                        else -> null
                    } ?: continue
                    zip.getInputStream(entry).use { copyLimited(it, File(tmp, target)) }
                }
            }
            File(tmp, DONE).writeText(if (native) NATIVE else OK)
            dir.deleteRecursively()
            if (!tmp.renameTo(dir)) throw IOException("could not move ${tmp.name} into place")
        }
        if (done.readText() == NATIVE) return null
        return dir.listFiles().orEmpty().filter { it.extension == "jar" }.sortedWith(compareBy({ it.name != CLASSES }, { it.name }))
    }

    private fun copyLimited(input: InputStream, to: File) {
        to.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_EXTRACTED_BYTES) throw IOException("${to.name} unpacks to more than $MAX_EXTRACTED_BYTES bytes")
                output.write(buffer, 0, read)
            }
        }
    }

    private fun key(declared: List<DeclaredLibrary>, platform: PlatformManifest): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(text: String) = digest.update((text + "\u0000").toByteArray())
        add(FORMAT)
        declared.map { "${it.coordinate}:${it.version}" }.sorted().forEach(::add)
        add(platform.kotlinVersion)
        platform.libraries.entries.map { "${it.key}:${it.value}" }.sorted().forEach(::add)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun readManifest(file: File): LibraryManifest? =
        runCatching { json.decodeFromString<LibraryManifest>(file.readText()) }.getOrNull()

    private fun writeManifest(file: File, manifest: LibraryManifest) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(LibraryManifest.serializer(), manifest))
        if (!tmp.renameTo(file)) throw IOException("could not write ${file.name}")
    }

    private companion object {
        const val FORMAT = "libraries-v1"
        const val DONE = "done"
        const val OK = "ok"
        const val NATIVE = "native"
        const val CLASSES = "classes.jar"
        const val MAX_EXTRACTED_BYTES = 256L * 1024 * 1024
    }
}

@Serializable
private class LibraryManifest(val key: String, val jars: List<String>)
