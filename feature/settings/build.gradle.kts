plugins {
    alias(libs.plugins.shroud.android.feature)
}

android {
    namespace = "com.shroudlabs.shroud.feature.settings"

    // BuildConfig.DEBUG keeps the developer section out of release builds (R8 drops the dead branches).
    buildFeatures.buildConfig = true
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.engine.agent)
    implementation(projects.engine.apk)
    implementation(projects.engine.github)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
