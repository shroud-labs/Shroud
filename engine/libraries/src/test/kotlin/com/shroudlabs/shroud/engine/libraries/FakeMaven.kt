package com.shroudlabs.shroud.engine.libraries

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** An in-memory Maven repository served over a Ktor [MockEngine]. */
internal class FakeMaven {
    private val files = HashMap<String, ByteArray>()
    val requests = mutableListOf<String>()
    var online = true

    val engine = MockEngine { request ->
        val url = request.url.toString()
        requests += url
        if (!online) throw java.net.UnknownHostException("offline")
        val path = url.removePrefix(MavenRepository.CENTRAL + "/").removePrefix(MavenRepository.GOOGLE + "/")
        val body = files[path] ?: return@MockEngine respond("", HttpStatusCode.NotFound)
        respond(ByteReadChannel(body), HttpStatusCode.OK)
    }

    fun client() = HttpClient(engine) { expectSuccess = false }

    fun put(group: String, module: String, version: String, extension: String, content: ByteArray) {
        files["${group.replace('.', '/')}/$module/$version/$module-$version.$extension"] = content
    }

    /** A jar-packaged POM library with [dependencies] as `group:module:version` (version may be empty). */
    fun pomLibrary(group: String, module: String, version: String, vararg dependencies: String, packaging: String = "jar") {
        val deps = dependencies.joinToString("") { d ->
            val (g, m, v) = (d.split(':') + "").take(3)
            "<dependency><groupId>$g</groupId><artifactId>$m</artifactId>" +
                (if (v.isNotEmpty()) "<version>$v</version>" else "") + "</dependency>"
        }
        put(
            group, module, version, "pom",
            """<project><groupId>$group</groupId><artifactId>$module</artifactId><version>$version</version>
               <packaging>$packaging</packaging><dependencies>$deps</dependencies></project>""".toByteArray(),
        )
        put(group, module, version, if (packaging == "aar") "aar" else "jar", jar("$module.Marker"))
    }

    /** A Gradle-metadata library whose Android variant lives in `<module>-android` (the KMP layout). */
    fun kmpLibrary(group: String, module: String, version: String, vararg dependencies: String) {
        put(group, module, version, "pom", gradlePom(group, module, version))
        put(
            group, module, version, "module",
            """{"formatVersion":"1.1","variants":[
                {"name":"metadataApiElements","attributes":{"org.gradle.usage":"kotlin-metadata","org.gradle.category":"library"}},
                {"name":"androidReleaseRuntime","attributes":{"org.gradle.usage":"java-runtime","org.gradle.category":"library",
                  "org.jetbrains.kotlin.platform.type":"androidJvm","com.android.build.api.attributes.BuildTypeAttr":"release"},
                  "available-at":{"url":"../../$module-android/$version/$module-android-$version.module","group":"$group","module":"$module-android","version":"$version"}}
            ]}""".toByteArray(),
        )
        val deps = dependencies.joinToString(",") { d ->
            val (g, m, v) = d.split(':')
            """{"group":"$g","module":"$m","version":{"requires":"$v"}}"""
        }
        val android = "$module-android"
        put(group, android, version, "pom", gradlePom(group, android, version))
        put(
            group, android, version, "module",
            """{"formatVersion":"1.1","variants":[
                {"name":"releaseApiElements","attributes":{"org.gradle.usage":"java-api","org.gradle.category":"library",
                  "org.jetbrains.kotlin.platform.type":"androidJvm","com.android.build.api.attributes.BuildTypeAttr":"release"}},
                {"name":"debugRuntimeElements","attributes":{"org.gradle.usage":"java-runtime","org.gradle.category":"library",
                  "org.jetbrains.kotlin.platform.type":"androidJvm","com.android.build.api.attributes.BuildTypeAttr":"debug"},
                  "files":[{"name":"wrong.aar","url":"$android-$version-debug.aar"}]},
                {"name":"releaseRuntimeElements","attributes":{"org.gradle.usage":"java-runtime","org.gradle.category":"library",
                  "org.jetbrains.kotlin.platform.type":"androidJvm","com.android.build.api.attributes.BuildTypeAttr":"release"},
                  "dependencies":[$deps],
                  "files":[{"name":"$android-$version.aar","url":"$android-$version.aar"}]}
            ]}""".toByteArray(),
        )
        put(group, android, version, "aar", aar("$android.Marker"))
    }

    private fun gradlePom(group: String, module: String, version: String) =
        """<project><!-- do_not_remove: published-with-gradle-metadata --><groupId>$group</groupId>
           <artifactId>$module</artifactId><version>$version</version></project>""".toByteArray()

    companion object {
        fun jar(className: String): ByteArray = zip(mapOf("${className.replace('.', '/')}.class" to byteArrayOf(1, 2, 3)))

        fun aar(className: String, native: Boolean = false, manifest: String = "<manifest/>"): ByteArray = zip(
            buildMap {
                put("AndroidManifest.xml", manifest.toByteArray())
                put("classes.jar", jar(className))
                put("libs/extra.jar", jar("$className.Extra"))
                if (native) put("jni/arm64-v8a/libx.so", byteArrayOf(0))
            },
        )

        fun zip(entries: Map<String, ByteArray>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                entries.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            return out.toByteArray()
        }
    }
}
