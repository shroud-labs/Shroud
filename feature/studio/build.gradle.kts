plugins {
    alias(libs.plugins.shroud.android.feature)
}

android {
    namespace = "com.shroudlabs.shroud.feature.studio"

    // BuildConfig.DEBUG keeps developer-mode UI out of release builds (R8 drops the dead branches).
    buildFeatures.buildConfig = true

    // The coordinator test builds a ProjectRepository on the JVM; its storage needs a Context stub.
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.engine.preview)
    implementation(projects.engine.voice)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
