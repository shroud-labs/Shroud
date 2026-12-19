import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "com.shroudlabs.shroud.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.compose.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "shroud.android.application"
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("androidLibrary") {
            id = "shroud.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidCompose") {
            id = "shroud.android.compose"
            implementationClass = "AndroidComposeConventionPlugin"
        }
        register("androidFeature") {
            id = "shroud.android.feature"
            implementationClass = "AndroidFeatureConventionPlugin"
        }
        register("compilerToolchain") {
            id = "shroud.android.compiler.toolchain"
            implementationClass = "CompilerToolchainConventionPlugin"
        }
        register("kotlinLibrary") {
            id = "shroud.kotlin.library"
            implementationClass = "KotlinLibraryConventionPlugin"
        }
    }
}
