plugins {
    alias(libs.plugins.shroud.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.shroudlabs.shroud.engine.github"

    // The device scenario drives engine:git, whose JGit needs desugaring in the test APK too.
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.koin.android)
    implementation(libs.kermit)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(projects.engine.git)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
