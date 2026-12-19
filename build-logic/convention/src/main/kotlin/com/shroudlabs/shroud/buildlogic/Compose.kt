package com.shroudlabs.shroud.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

internal fun Project.configureCompose(android: CommonExtension) {
    pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
    android.buildFeatures.compose = true
    dependencies {
        add("implementation", libs.library("compose-ui"))
        add("implementation", libs.library("compose-foundation"))
        add("implementation", libs.library("compose-material3"))
        add("implementation", libs.library("compose-ui-tooling-preview"))
        add("debugImplementation", libs.library("compose-ui-tooling"))
    }
}
