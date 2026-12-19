plugins {
    alias(libs.plugins.shroud.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.shroudlabs.shroud.engine.libraries"
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.core)
    api(projects.core.domain)
    api(projects.engine.workspace)
}
