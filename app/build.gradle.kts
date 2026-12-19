plugins {
    alias(libs.plugins.shroud.android.application)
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
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
