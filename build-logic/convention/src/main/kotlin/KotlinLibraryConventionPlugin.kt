import com.shroudlabs.shroud.buildlogic.libs
import com.shroudlabs.shroud.buildlogic.library
import com.shroudlabs.shroud.buildlogic.version
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

class KotlinLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        val jvmTarget = libs.version("jvmTarget")
        extensions.configure<JavaPluginExtension> {
            val java = JavaVersion.toVersion(jvmTarget)
            sourceCompatibility = java
            targetCompatibility = java
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                this.jvmTarget.set(JvmTarget.fromTarget(jvmTarget))
            }
        }
        dependencies {
            add("testImplementation", libs.library("kotlin-test-junit"))
        }
    }
}
