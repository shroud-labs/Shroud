plugins {
    alias(libs.plugins.shroud.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.shroud.android.compiler.toolchain)
}

android {
    namespace = "com.shroudlabs.shroud"

    defaultConfig {
        applicationId = "com.shroudlabs.shroud"
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // engine:git enables desugaring for JGit, which requires it in the app too.
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation(projects.core.designsystem)
    implementation(projects.core.data)
    implementation(projects.engine.agent)
    implementation(projects.engine.apk)
    implementation(projects.engine.compiler)
    implementation(projects.engine.git)
    implementation(projects.engine.github)
    implementation(projects.engine.libraries)
    implementation(projects.engine.preview)
    implementation(projects.engine.voice)
    implementation(projects.engine.workspace)
    implementation(projects.feature.projects)
    implementation(projects.feature.publish)
    implementation(projects.feature.settings)
    implementation(projects.feature.studio)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.workmanager)
    implementation(libs.kermit)
    implementation(libs.kotlinx.serialization.json)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    androidTestImplementation(libs.kotlin.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
