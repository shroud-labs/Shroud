plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.engine.apk"

    buildFeatures {
        aidl = true
    }
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.engine.compiler)
    implementation(projects.engine.github)
    implementation(projects.engine.libraries)
    // ASM (shaded inside kotlinc) writes the R and BuildConfig classes; D8 merges dex.
    implementation(libs.kotlin.compiler.embeddable)
    implementation(libs.r8)
    implementation(libs.apksig)
    implementation(libs.androidx.core.ktx)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.test)
}
