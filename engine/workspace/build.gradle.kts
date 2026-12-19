plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.engine.workspace"
}

dependencies {
    api(projects.core.domain)
    api(projects.core.data)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)
}
