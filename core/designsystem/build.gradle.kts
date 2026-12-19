plugins {
    alias(libs.plugins.shroud.android.compose)
}

android {
    namespace = "com.shroudlabs.shroud.core.designsystem"
}

dependencies {
    implementation(libs.androidx.lifecycle.runtime.compose)
}
