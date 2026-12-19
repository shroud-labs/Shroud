plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.core.data"
}

dependencies {
    api(projects.core.domain)
    api(libs.androidx.datastore.preferences)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)
}
