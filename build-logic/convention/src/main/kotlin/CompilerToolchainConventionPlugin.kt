import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.shroudlabs.shroud.buildlogic.CopyCompilerToolchain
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
 * Bundles the Shroud platform (`gradle/platform.versions.toml`) for variants that carry
 * engine:compiler: the variant depends on every platform library, and the platform's resolved
 * closure becomes the compile jars, so code compiled on the phone links against exactly the
 * versions Shroud runs (S4 gotcha 6). Also packages the kotlinc plugins and the platform manifest.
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
        configurations.matching { it.name == "${COMPILER_FLAVOR}Implementation" }.configureEach {
            platformLibraries.forEach { dependencies.addLater(it) }
        }

        val androidPlatform = "android-${libs.version("compileSdk")}.${libs.version("compileSdkMinor")}"
        val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
        components.onVariants(components.selector().withFlavor("preview" to COMPILER_FLAVOR)) { variant ->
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
                kotlinVersion.set(platform.version("kotlin"))
                aars.from(aarArtifacts.artifactFiles)
                aarIds.set(provider { aarArtifacts.artifacts.map { coordinate(it.id.componentIdentifier as ModuleComponentIdentifier) } })
                jars.from(jarArtifacts.artifactFiles)
                jarIds.set(provider { jarArtifacts.artifacts.map { coordinate(it.id.componentIdentifier as ModuleComponentIdentifier) } })
                androidJar.set(components.sdkComponents.sdkDirectory.map { it.file("platforms/$androidPlatform/android.jar") })
                compilerPlugins.from(pluginJars)
                keepRules.set(rootProject.layout.projectDirectory.file("engine/compiler/consumer-rules.pro"))
            }
            variant.sources.assets?.addGeneratedSourceDirectory(task, CopyCompilerToolchain::outputDir)
            // kotlinc reads its own resources (extension XMLs, builtins) at runtime; keep every copy.
            variant.packaging.resources.pickFirsts.add("**/*")
        }
    }

    private fun coordinate(id: ModuleComponentIdentifier) = "${id.group}:${id.module}:${id.version}"

    private companion object {
        const val COMPILER_FLAVOR = "dev"
    }
}
