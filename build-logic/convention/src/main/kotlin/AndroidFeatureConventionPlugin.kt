import com.android.build.api.dsl.LibraryExtension
import com.shroudlabs.shroud.buildlogic.configureCompose
import com.shroudlabs.shroud.buildlogic.libs
import com.shroudlabs.shroud.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("shroud.android.library")
        extensions.configure<LibraryExtension> {
            configureCompose(this)
        }
        dependencies {
            add("implementation", libs.library("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.library("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.library("koin-android"))
            add("implementation", libs.library("koin-androidx-compose"))
            add("implementation", libs.library("kotlinx-coroutines-android"))
        }
    }
}
