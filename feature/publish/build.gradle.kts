plugins {
    alias(libs.plugins.shroud.android.feature)
}

android {
    namespace = "com.shroudlabs.shroud.feature.publish"

    // The publisher test builds a ProjectRepository on the JVM; its storage needs a Context stub.
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.engine.apk)
    implementation(projects.engine.github)
    implementation(projects.engine.workspace)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}
