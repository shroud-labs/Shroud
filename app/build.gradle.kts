plugins {
    alias(libs.plugins.shroud.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.shroudlabs.shroud"

    defaultConfig {
        applicationId = "com.shroudlabs.shroud"
        versionCode = 1
        versionName = "0.1.0"
    }

    flavorDimensions += "preview"
    productFlavors {
        create("play") {
            dimension = "preview"
        }
        // Sideloaded only; will host the compiled preview (B3), which needs minSdk 30 here.
        create("dev") {
            dimension = "preview"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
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
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.koin.android)
    implementation(libs.kermit)
    implementation(libs.kotlinx.serialization.json)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
