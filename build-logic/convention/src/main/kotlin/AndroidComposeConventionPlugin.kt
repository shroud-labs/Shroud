import com.android.build.api.dsl.LibraryExtension
import com.shroudlabs.shroud.buildlogic.configureCompose
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("shroud.android.library")
        extensions.configure<LibraryExtension> {
            configureCompose(this)
        }
    }
}
