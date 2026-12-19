import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.shroudlabs.shroud.buildlogic.CopyCompilerToolchain
import com.shroudlabs.shroud.buildlogic.libs
import com.shroudlabs.shroud.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.attributes.Attribute
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

/**
 * Packages what engine:compiler needs at runtime into the app's assets, for variants that include
 * it. The classpath jars come from the variant's own runtime classpath, so code compiled on the
 * phone links against exactly the library versions Shroud runs (S4 gotcha 6).
 */
class CompilerToolchainConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        val pluginJar = configurations.create("composeCompilerPluginJar") {
            isCanBeConsumed = false
            isTransitive = false
        }
        dependencies.add(
            pluginJar.name,
            "org.jetbrains.kotlin:kotlin-compose-compiler-plugin-embeddable:${libs.version("kotlin")}",
        )
        val androidPlatform = "android-${libs.version("compileSdk")}.${libs.version("compileSdkMinor")}"

        val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
        components.onVariants(components.selector().withFlavor("preview" to COMPILER_FLAVOR)) { variant ->
            val runtime = configurations.getByName("${variant.name}RuntimeClasspath")
            fun raw(type: String) = runtime.incoming.artifactView {
                lenient(true)
                attributes { attribute(Attribute.of("artifactType", String::class.java), type) }
                componentFilter { id -> id is ModuleComponentIdentifier && id.isCompileClasspathLibrary() }
            }.artifacts
            val aarArtifacts = raw("aar")
            val jarArtifacts = raw("jar")
            val task = tasks.register<CopyCompilerToolchain>("copy${variant.name.replaceFirstChar { it.uppercase() }}CompilerToolchain") {
                aars.from(aarArtifacts.artifactFiles)
                aarNames.set(provider { aarArtifacts.artifacts.map { jarName(it.id.componentIdentifier) } })
                jars.from(jarArtifacts.artifactFiles)
                jarNames.set(provider { jarArtifacts.artifacts.map { jarName(it.id.componentIdentifier) } })
                androidJar.set(components.sdkComponents.sdkDirectory.map { it.file("platforms/$androidPlatform/android.jar") })
                composePluginJar.from(pluginJar)
            }
            variant.sources.assets?.addGeneratedSourceDirectory(task, CopyCompilerToolchain::outputDir)
            // kotlinc reads its own resources (extension XMLs, builtins) at runtime; keep every copy.
            variant.packaging.resources.pickFirsts.add("**/*")
        }
    }

    private fun jarName(id: ComponentIdentifier): String =
        (id as ModuleComponentIdentifier).let { "${it.group}_${it.module}_${it.version}.jar" }

    private fun ModuleComponentIdentifier.isCompileClasspathLibrary(): Boolean =
        CLASSPATH_GROUP_PREFIXES.any { group.startsWith(it) } || (group == "org.jetbrains.kotlin" && module == "kotlin-stdlib")

    private companion object {
        const val COMPILER_FLAVOR = "dev"
        val CLASSPATH_GROUP_PREFIXES = listOf("androidx.", "org.jetbrains.kotlinx", "io.insert-koin")
    }
}
