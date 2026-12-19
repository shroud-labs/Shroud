plugins {
    alias(libs.plugins.shroud.android.compose)
}

android {
    namespace = "com.shroudlabs.shroud.engine.preview"

    buildFeatures {
        aidl = true
    }

    // SurfaceControlViewHost. The dev flavor (the only consumer until C4) is minSdk 30 too.
    defaultConfig {
        minSdk = 30
    }
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.engine.compiler)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
