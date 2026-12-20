plugins {
    alias(libs.plugins.shroud.android.feature)
}

android {
    namespace = "com.shroudlabs.shroud.feature.projects"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.engine.workspace)
    implementation(projects.engine.apk)
    implementation(projects.engine.github)
    implementation(projects.engine.libraries)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
