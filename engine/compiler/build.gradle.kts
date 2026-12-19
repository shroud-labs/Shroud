plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.engine.compiler"

    buildFeatures {
        aidl = true
    }

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(projects.engine.workspace)
    implementation(projects.engine.libraries)
    implementation(libs.kotlin.compiler.embeddable)
    implementation(libs.kotlin.compose.compiler.plugin.embeddable)
    implementation(libs.kotlin.serialization.compiler.plugin.embeddable)
    implementation(libs.r8)
    // javax.xml.stream is missing on Android; IntelliJ core reads its extension XMLs through it (S4).
    implementation(libs.stax.api)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kermit)

    testImplementation(libs.kotlinx.coroutines.test)
}
