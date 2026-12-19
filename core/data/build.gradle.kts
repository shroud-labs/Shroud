plugins {
    alias(libs.plugins.shroud.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.shroudlabs.shroud.core.data"
}

dependencies {
    api(projects.core.domain)
    api(libs.androidx.datastore.preferences)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
