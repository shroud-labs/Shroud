package com.shroudlabs.shroud.engine.preview

import android.content.ContentProvider
import android.content.Context
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.content.res.Resources
import android.content.res.loader.AssetsProvider
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.net.URL
import java.util.Collections
import java.util.Enumeration

/**
 * The wrapped app's run-time files (C6 resources folder) as class loader resources, the way Java
 * resources of a real APK are found; older Compose resources (`painterResource("x.xml")`) read
 * through it. It sits between Shroud's loader and the app's in-memory dex loader (which is final)
 * and loads no classes itself.
 */
internal class AppResourceLoader(parent: ClassLoader, private val dir: File) : ClassLoader(parent) {
    override fun findResource(name: String): URL? = AppResources.file(dir, name)?.toURI()?.toURL()

    override fun findResources(name: String): Enumeration<URL> = Collections.enumeration(listOfNotNull(findResource(name)))
}

/** Serves the app's run-time files and starts its libraries' content providers in `:preview`. */
internal object AppResources {
    private const val TAG = "AppResources"
    private const val ASSETS = "assets/"

    /**
     * Adds [dir] as assets to [resources] (process-wide in `:preview`, which runs one build), so
     * `context.assets.open("composeResources/…")`, `Font(path, assets)` and the Compose resources
     * reader find the app's files. Public loader API (API 30+); no APK is built.
     */
    fun install(resources: Resources, dir: File) {
        val loader = ResourcesLoader().apply { addProvider(ResourcesProvider.empty(DirectoryAssets(dir))) }
        resources.addLoaders(loader)
    }

    /** [name] inside [dir], or null if it is missing or escapes the folder. */
    fun file(dir: File, name: String): File? {
        val root = dir.canonicalFile
        val file = File(root, name.trimStart('/')).canonicalFile
        return file.takeIf { it.isFile && it.path.startsWith(root.path + File.separator) }
    }

    /**
     * Starts the `ContentProvider`s that the app's downloaded libraries declare, as Android would
     * at app start (components-resources sets its Context this way). Only classes from the app's
     * own [loader]; a provider that fails is logged and skipped, like a missing optional feature.
     */
    fun startProviders(loader: ClassLoader, context: Context, names: List<String>) {
        for (name in names) {
            try {
                val type = loader.loadClass(name)
                if (type.classLoader !== loader || !ContentProvider::class.java.isAssignableFrom(type)) continue
                val provider = type.getDeclaredConstructor().newInstance() as ContentProvider
                val info = ProviderInfo().apply {
                    this.name = name
                    packageName = context.packageName
                    authority = "${context.packageName}.preview.$name"
                    exported = false
                }
                provider.attachInfo(context, info)
            } catch (e: ReflectiveOperationException) {
                Log.w(TAG, "could not start provider $name", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "provider $name failed to start", e)
            } catch (e: LinkageError) {
                Log.w(TAG, "provider $name doesn't link", e)
            }
        }
    }

    /** Asked for APK paths: `assets/x` for `assets.open("x")`, plus `resources.arsc` and the like, which it doesn't have. */
    private class DirectoryAssets(private val dir: File) : AssetsProvider {
        override fun loadAssetFd(path: String, accessMode: Int): AssetFileDescriptor? {
            if (!path.startsWith(ASSETS)) return null
            val file = file(dir, path.removePrefix(ASSETS)) ?: return null
            return AssetFileDescriptor(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY), 0, file.length())
        }
    }
}
