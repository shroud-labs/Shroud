plugins {
    alias(libs.plugins.shroud.android.compose)
}

android {
    namespace = "com.shroudlabs.shroud.engine.preview"

    buildFeatures {
        aidl = true
    }
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.engine.compiler)
    implementation(projects.engine.workspace)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
