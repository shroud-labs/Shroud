package com.shroudlabs.shroud.engine.libraries

import kotlinx.coroutines.CancellationException

/** Why a library can't be used on the phone. [library] is `group:module` or `group:module:version`. */
sealed interface LibraryProblem {
    val library: String

    /** For the agent and logs; the import report has its own copy. */
    val message: String

    data class NotFound(override val library: String) : LibraryProblem {
        override val message get() = "Library $library was not found on Maven Central or Google Maven."
    }

    data class NoVersion(override val library: String) : LibraryProblem {
        override val message get() = "Library $library has no version; declare one (BOMs are not supported)."
    }

    data class NoAndroidVariant(override val library: String) : LibraryProblem {
        override val message get() = "Library $library has no Android or JVM variant."
    }

    data class Unreadable(override val library: String) : LibraryProblem {
        override val message get() = "The published metadata of $library could not be read."
    }

    /** It (or something it uses) needs a newer version of a library Shroud bundles. */
    data class NeedsNewerPlatform(override val library: String, val requested: String, val platform: String) : LibraryProblem {
        override val message get() = "$library $requested is needed, but Shroud bundles $platform."
    }

    data class NativeCode(override val library: String) : LibraryProblem {
        override val message get() = "Library $library contains native code, which Shroud can't load."
    }
}

internal class ResolvedLibrary(val coordinate: Coordinate, val version: String, val files: List<MavenFile>)

internal class Resolution(val libraries: List<ResolvedLibrary>, val problems: List<LibraryProblem>)

/**
 * Resolves an app's libraries for Android the way Gradle would in the cases that matter: Gradle
 * module metadata first (Android variant, KMP redirects), POMs otherwise, transitive dependencies,
 * highest requested version wins. Anything the platform bundles is never downloaded: the
 * platform wins, except that a request for a newer minor or major version is a problem.
 */
internal class LibraryResolver(
    private val repository: MavenRepository,
    private val platform: PlatformManifest,
    private val offline: Boolean,
) {
    private sealed interface Loaded {
        class Node(val node: LibraryNode, val files: List<MavenFile>) : Loaded
        class Problem(val problem: LibraryProblem) : Loaded
    }

    private val loaded = HashMap<Pair<Coordinate, String>, Loaded>()

    /** @throws LibraryDownloadException when a repository can't be reached and the file isn't cached. */
    suspend fun resolve(roots: List<DeclaredLibrary>): Resolution {
        val requests = roots.map { Requested(it.coordinate, it.version) }
        val selected = LinkedHashMap<Coordinate, String>()
        val queue = ArrayDeque<Coordinate>()
        fun select(request: Requested) {
            if (platform.match(request.coordinate.group, request.coordinate.module, request.version) != PlatformMatch.NotInPlatform) return
            val version = request.version ?: return
            val current = selected[request.coordinate]
            if (current == null || MavenVersion.compare(version, current) > 0) {
                selected[request.coordinate] = version
                queue += request.coordinate
            }
        }
        requests.forEach(::select)
        while (queue.isNotEmpty()) {
            val coordinate = queue.removeFirst()
            (load(coordinate, selected.getValue(coordinate)) as? Loaded.Node)?.node?.dependencies?.forEach(::select)
        }
        return collect(requests, selected)
    }

    /** Walks what is reachable with the selected versions; only its problems count. */
    private suspend fun collect(roots: List<Requested>, selected: Map<Coordinate, String>): Resolution {
        val problems = LinkedHashSet<LibraryProblem>()
        fun check(request: Requested, direct: Boolean): Coordinate? {
            val c = request.coordinate
            when (val match = platform.match(c.group, c.module, request.version)) {
                is PlatformMatch.Provided -> return null
                is PlatformMatch.NewerThanPlatform -> {
                    if (direct || !sameMinor(match.requested, match.platformVersion)) {
                        problems += LibraryProblem.NeedsNewerPlatform(c.toString(), match.requested, match.platformVersion)
                    }
                    return null
                }
                PlatformMatch.NotInPlatform -> {}
            }
            if (c !in selected) problems += LibraryProblem.NoVersion(c.toString())
            return c.takeIf { it in selected }
        }
        val visited = LinkedHashSet<Coordinate>()
        val queue = ArrayDeque(roots.mapNotNull { check(it, direct = true) })
        val libraries = mutableListOf<ResolvedLibrary>()
        while (queue.isNotEmpty()) {
            val coordinate = queue.removeFirst()
            if (!visited.add(coordinate)) continue
            val version = selected.getValue(coordinate)
            when (val result = load(coordinate, version)) {
                is Loaded.Problem -> problems += result.problem
                is Loaded.Node -> {
                    libraries += ResolvedLibrary(coordinate, version, result.files)
                    result.node.dependencies.mapNotNullTo(queue) { check(it, direct = false) }
                }
            }
        }
        return Resolution(libraries, problems.toList())
    }

    private suspend fun load(coordinate: Coordinate, version: String): Loaded =
        loaded.getOrPut(coordinate to version) { read(coordinate, version) }

    private suspend fun read(coordinate: Coordinate, version: String): Loaded {
        val name = "$coordinate:$version"
        return try {
            val pom = fetchText(MavenFile.of(coordinate, version, "pom"))
                ?: return Loaded.Problem(LibraryProblem.NotFound(name))
            val module = if (Pom.usesGradleMetadata(pom)) fetchText(MavenFile.of(coordinate, version, "module")) else null
            val node = if (module != null) {
                GradleModule.androidNode(module) ?: return Loaded.Problem(LibraryProblem.NoAndroidVariant(name))
            } else {
                Pom.node(Pom.parse(pom)) { ref ->
                    fetchText(MavenFile(ref.group, ref.artifact, ref.version, "${ref.artifact}-${ref.version}.pom"))?.let(Pom::parse)
                }
            }
            Loaded.Node(node, node.files.map { MavenFile(coordinate.group, coordinate.module, version, it) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryDownloadException) {
            throw e
        } catch (e: Exception) {
            Loaded.Problem(LibraryProblem.Unreadable(name))
        }
    }

    private suspend fun fetchText(file: MavenFile): String? = repository.fetch(file, offline)?.readText()

    private fun sameMinor(a: String, b: String): Boolean = minorLine(a) == minorLine(b)

    private fun minorLine(version: String): List<String> = version.split('.', '-').take(2)
}
