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

    flavorDimensions += "preview"
    productFlavors {
        create("play") {
            dimension = "preview"
        }
        // Sideloaded only; carries engine:compiler and its toolchain assets until C4 removes flavors.
        create("dev") {
            dimension = "preview"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            // SurfaceControlViewHost (engine:preview). C4 makes 30 the minSdk of the whole app.
            minSdk = 30
        }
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
    implementation(projects.engine.git)
    implementation(projects.engine.github)
    implementation(projects.engine.runtime)
    implementation(projects.engine.voice)
    implementation(projects.engine.workspace)
    implementation(projects.feature.projects)
    "devImplementation"(projects.engine.compiler)
    "devImplementation"(projects.engine.libraries)
    "devImplementation"(projects.engine.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.koin.android)
    implementation(libs.kermit)
    implementation(libs.kotlinx.serialization.json)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    androidTestImplementation(libs.kotlin.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
