import com.android.build.api.dsl.ApplicationExtension
import com.shroudlabs.shroud.buildlogic.configureCompose
import com.shroudlabs.shroud.buildlogic.configureKotlinAndroid
import com.shroudlabs.shroud.buildlogic.libs
import com.shroudlabs.shroud.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        extensions.configure<ApplicationExtension> {
            configureKotlinAndroid(this)
            configureCompose(this)
            defaultConfig.targetSdk = libs.version("targetSdk").toInt()
        }
    }
}
