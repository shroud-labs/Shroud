package com.shroudlabs.shroud.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project

internal fun Project.configureKotlinAndroid(android: CommonExtension) {
    android.apply {
        compileSdk {
            version = release(libs.version("compileSdk").toInt()) {
                minorApiLevel = libs.version("compileSdkMinor").toInt()
            }
        }
        defaultConfig.minSdk = libs.version("minSdk").toInt()
        compileOptions.apply {
            val java = JavaVersion.toVersion(libs.version("jvmTarget"))
            sourceCompatibility = java
            targetCompatibility = java
        }
    }
}
