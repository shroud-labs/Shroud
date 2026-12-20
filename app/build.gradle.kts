plugins {
    alias(libs.plugins.shroud.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.shroud.android.compiler.toolchain)
}

android {
    namespace = "com.shroudlabs.shroud"

    defaultConfig {
        applicationId = "com.shroudlabs.shroud"
        // The release workflow derives both from the vX.Y.Z tag (versionCode = X*1_000_000 + Y*1_000 + Z).
        versionCode = providers.environmentVariable("SHROUD_VERSION_CODE").map(String::toInt).getOrElse(1)
        versionName = providers.environmentVariable("SHROUD_VERSION_NAME").getOrElse("0.1.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // engine:git enables desugaring for JGit, which requires it in the app too.
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    // The release key exists only as CI secrets (and the maintainer's offline backup). Without
    // SHROUD_KEYSTORE_PATH a local release build is unsigned.
    val keystorePath = providers.environmentVariable("SHROUD_KEYSTORE_PATH").orNull
    val releaseSigning = keystorePath?.let {
        signingConfigs.create("release") {
            storeFile = file(it)
            storePassword = providers.environmentVariable("SHROUD_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("SHROUD_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("SHROUD_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            signingConfig = releaseSigning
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
