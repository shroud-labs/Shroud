package com.shroudlabs.shroud.engine.compiler

import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import java.io.File

object DexBuilder {
    const val MIN_API = 26

    /** Dexes [classesDir] into [dexDir] (`classes.dex`, `classes2.dex`, …) and returns the files in order. */
    fun run(classesDir: File, classpath: List<File>, toolchain: Toolchain, dexDir: File): List<File> {
        val classFiles = classesDir.walkTopDown().filter { it.isFile && it.extension == "class" }.map { it.toPath() }.toList()
        dexDir.deleteRecursively()
        dexDir.mkdirs()
        if (classFiles.isEmpty()) return emptyList()
        D8.run(
            D8Command.builder()
                .addProgramFiles(classFiles)
                .apply { toolchain.androidJar?.let { addLibraryFiles(it.toPath()) } }
                .addClasspathFiles((toolchain.libraries + classpath).map { it.toPath() })
                .setMinApiLevel(MIN_API)
                .setMode(CompilationMode.DEBUG)
                .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
                .build(),
        )
        return dexFiles(dexDir)
    }

    /**
     * Dexes a whole library [jar] on its own; [classpath] only resolves its supertypes. A platform
     * jar passes `withToolchainClasspath = false`, since it is itself one of the toolchain jars.
     */
    fun runJar(
        jar: File,
        classpath: List<File>,
        toolchain: Toolchain,
        dexDir: File,
        withToolchainClasspath: Boolean = true,
    ): List<File> {
        dexDir.deleteRecursively()
        dexDir.mkdirs()
        D8.run(
            D8Command.builder()
                .addProgramFiles(jar.toPath())
                .apply { toolchain.androidJar?.let { addLibraryFiles(it.toPath()) } }
                .addClasspathFiles(((if (withToolchainClasspath) toolchain.libraries else emptyList()) + classpath).map { it.toPath() })
                .setMinApiLevel(MIN_API)
                .setMode(CompilationMode.RELEASE)
                .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
                .build(),
        )
        return dexFiles(dexDir)
    }

    /** Merges already-dexed [dexFiles] into as few files as the method and field limits allow. */
    fun merge(dexFiles: List<File>, dexDir: File): List<File> {
        dexDir.deleteRecursively()
        dexDir.mkdirs()
        if (dexFiles.isEmpty()) return emptyList()
        D8.run(
            D8Command.builder()
                .addProgramFiles(dexFiles.map { it.toPath() })
                .setMinApiLevel(MIN_API)
                .setMode(CompilationMode.RELEASE)
                .setOutput(dexDir.toPath(), OutputMode.DexIndexed)
                .build(),
        )
        return dexFiles(dexDir)
    }

    fun dexFiles(dir: File): List<File> =
        dir.listFiles().orEmpty().filter { it.extension == "dex" }.sortedWith(compareBy({ it.name.length }, { it.name }))
}
