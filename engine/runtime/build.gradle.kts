plugins {
    alias(libs.plugins.shroud.android.compose)
}

android {
    namespace = "com.shroudlabs.shroud.engine.runtime"
}

dependencies {
    api(projects.core.domain)
    implementation(projects.engine.workspace)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
