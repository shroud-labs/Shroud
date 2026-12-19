import com.android.build.api.dsl.LibraryExtension
import com.shroudlabs.shroud.buildlogic.configureKotlinAndroid
import com.shroudlabs.shroud.buildlogic.libs
import com.shroudlabs.shroud.buildlogic.library
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        extensions.configure<LibraryExtension> {
            configureKotlinAndroid(this)
            defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
        dependencies {
            add("testImplementation", libs.library("kotlin-test-junit"))
            add("androidTestImplementation", libs.library("kotlin-test-junit"))
            add("androidTestImplementation", libs.library("androidx-test-runner"))
            add("androidTestImplementation", libs.library("androidx-test-ext-junit"))
        }
    }
}
