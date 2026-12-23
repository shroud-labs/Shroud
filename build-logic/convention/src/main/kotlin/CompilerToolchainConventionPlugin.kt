import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.shroudlabs.shroud.buildlogic.CopyCompilerToolchain
import com.shroudlabs.shroud.buildlogic.DownloadAapt2
import com.shroudlabs.shroud.buildlogic.libs
import com.shroudlabs.shroud.buildlogic.shroudPlatform
import com.shroudlabs.shroud.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.attributes.Attribute
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

/**
 * Bundles the Shroud platform (`gradle/platform.versions.toml`) into every app variant: the app
 * depends on every platform library, and the platform's resolved
 * closure becomes the compile jars, so code compiled on the phone links against exactly the
 * versions Shroud runs (S4 gotcha 6). Also packages the kotlinc plugins and the platform manifest,
 * and aapt2 for the on-phone APK build (P6).
 */
class CompilerToolchainConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        val pluginJars = configurations.create("kotlinCompilerPluginJars") {
            isCanBeConsumed = false
            isTransitive = false
        }
        listOf("compose", "serialization").forEach { plugin ->
            dependencies.add(pluginJars.name, "org.jetbrains.kotlin:kotlin-$plugin-compiler-plugin-embeddable:${libs.version("kotlin")}")
        }

        val platform = shroudPlatform
        val platformLibraries = platform.libraryAliases.map { platform.findLibrary(it).get() }
        val platformModules = platformLibraries.map { library -> library.get().module.let { "${it.group}:${it.name}" } }
        val catalogEntries = platform.libraryAliases.zip(platformLibraries) { alias, library ->
            library.get().let { "$alias=${it.module.group}:${it.module.name}:${it.versionConstraint.requiredVersion}" }
        }
        configurations.named("implementation") {
            platformLibraries.forEach { dependencies.addLater(it) }
        }

        val androidPlatform = "android-${libs.version("compileSdk")}.${libs.version("compileSdkMinor")}"
        val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
        val android = extensions.getByType<ApplicationExtension>()
        val aapt2 = tasks.register<DownloadAapt2>("downloadAapt2") {
            releaseUrl.set(AAPT2_RELEASE)
            archives.set(AAPT2_ARCHIVES)
            outputDir.set(layout.buildDirectory.dir("generated/aapt2"))
        }
        components.onVariants { variant ->
            val buildTools = android.buildToolsVersion
            val runtime = configurations.getByName("${variant.name}RuntimeClasspath")
            fun raw(type: String) = runtime.incoming.artifactView {
                lenient(true)
                attributes { attribute(Attribute.of("artifactType", String::class.java), type) }
                componentFilter { it is ModuleComponentIdentifier }
            }.artifacts
            val aarArtifacts = raw("aar")
            val jarArtifacts = raw("jar")
            val task = tasks.register<CopyCompilerToolchain>("copy${variant.name.replaceFirstChar { it.uppercase() }}CompilerToolchain") {
                resolvedGraph.set(runtime.incoming.resolutionResult.rootComponent)
                platformRoots.set(platformModules)
                platformCatalog.set(catalogEntries)
                kotlinVersion.set(platform.version("kotlin"))
                aars.from(aarArtifacts.artifactFiles)
                aarIds.set(provider { aarArtifacts.artifacts.map { coordinate(it.id.componentIdentifier as ModuleComponentIdentifier) } })
                aarPaths.set(provider { aarArtifacts.artifacts.map { it.file.path } })
                jars.from(jarArtifacts.artifactFiles)
                jarIds.set(provider { jarArtifacts.artifacts.map { coordinate(it.id.componentIdentifier as ModuleComponentIdentifier) } })
                jarPaths.set(provider { jarArtifacts.artifacts.map { it.file.path } })
                androidJar.set(components.sdkComponents.sdkDirectory.map { it.file("platforms/$androidPlatform/android.jar") })
                compilerPlugins.from(pluginJars)
                hostAapt2.set(components.sdkComponents.sdkDirectory.map { it.file("build-tools/$buildTools/aapt2") })
                keepRules.set(rootProject.layout.projectDirectory.file("engine/compiler/consumer-rules.pro"))
            }
            variant.sources.assets?.addGeneratedSourceDirectory(task, CopyCompilerToolchain::outputDir)
            variant.sources.jniLibs?.addGeneratedSourceDirectory(aapt2, DownloadAapt2::outputDir)
            // aapt2 must be a real file in the native library dir to be executable.
            variant.packaging.jniLibs.useLegacyPackaging.set(true)
            // That flag also makes AGP store dex uncompressed (~190 MB here); keep dex compressed.
            variant.packaging.dex.useLegacyPackaging.set(true)
            // kotlinc reads its own resources (extension XMLs, builtins) at runtime; keep every copy.
            variant.packaging.resources.pickFirsts.add("**/*")
        }
    }

    private companion object {
        const val AAPT2_RELEASE = "https://github.com/lzhiyong/android-sdk-tools/releases/download/37.0.0"
        val AAPT2_ARCHIVES = mapOf(
            "arm64-v8a" to "android-sdk-tools-static-aarch64.zip|f6a4783f86e4edb164df6e5444681f817039f5a75f626299e55904e82795e234",
            "x86_64" to "android-sdk-tools-static-x86_64.zip|b8b96361426c9afa9fec8dd2eb46b1af8d670df1972c95ae6f6625e8c2590347",
        )
    }

    private fun coordinate(id: ModuleComponentIdentifier) = "${id.group}:${id.module}:${id.version}"
}
