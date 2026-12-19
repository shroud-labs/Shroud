plugins {
    alias(libs.plugins.shroud.android.library)
}

android {
    namespace = "com.shroudlabs.shroud.engine.git"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    // The scenario runs on the JVM for speed and on a device for the acceptance check.
    sourceSets {
        getByName("test").kotlin.directories += "src/sharedTest/kotlin"
        getByName("androidTest").kotlin.directories += "src/sharedTest/kotlin"
    }

    // JGit targets the full JDK; desugaring backfills java.time and friends below API 33.
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.data)
    implementation(libs.jgit)
    implementation(libs.slf4j.nop)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kermit)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
