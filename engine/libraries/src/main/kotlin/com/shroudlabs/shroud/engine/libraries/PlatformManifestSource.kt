package com.shroudlabs.shroud.engine.libraries

import android.content.Context
import java.io.FileNotFoundException

/** Reads the platform manifest the build packages next to the compiler toolchain. */
class PlatformManifestSource(private val context: Context) {
    private val manifest: PlatformManifest? by lazy {
        try {
            context.assets.open(ASSET).bufferedReader().use { PlatformManifest.parse(it.readText()) }
        } catch (_: FileNotFoundException) {
            null
        }
    }

    /** Null in builds without the compiler toolchain (the play flavor until C4). */
    fun load(): PlatformManifest? = manifest

    private companion object {
        const val ASSET = "toolchain/platform.json"
    }
}
