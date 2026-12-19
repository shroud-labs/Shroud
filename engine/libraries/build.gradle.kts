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
}
