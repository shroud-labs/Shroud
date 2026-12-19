package com.shroudlabs.shroud.engine.libraries

import android.content.Context

/** Reads the platform manifest the build packages next to the compiler toolchain. */
class PlatformManifestSource(private val context: Context) {
    private val manifest: PlatformManifest by lazy {
        context.assets.open(ASSET).bufferedReader().use { PlatformManifest.parse(it.readText()) }
    }

    fun load(): PlatformManifest = manifest

    private companion object {
        const val ASSET = "toolchain/platform.json"
    }
}
