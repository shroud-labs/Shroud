plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.engine.agent"
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.engine.workspace)
    implementation(libs.anthropic.java)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(projects.engine.runtime)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
