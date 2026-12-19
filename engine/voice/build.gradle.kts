plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.engine.voice"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    androidTestImplementation(libs.kotlinx.coroutines.test)
}
