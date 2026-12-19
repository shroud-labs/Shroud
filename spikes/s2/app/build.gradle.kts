plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.shroud.spike.s2"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.shroud.spike.s2"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    flavorDimensions += "parser"
    productFlavors {
        create("hand") { dimension = "parser"; applicationIdSuffix = ".hand" }
        create("ts") { dimension = "parser"; applicationIdSuffix = ".ts" }
        create("psi") {
            dimension = "parser"
            applicationIdSuffix = ".psi"
            proguardFile("proguard-psi.pro")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf("META-INF/**", "kotlin/**", "**/*.properties", "messages/**", "misc/**")
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.material3:material3:1.5.0")

    "tsImplementation"("com.itsaky.androidide:android-tree-sitter:3.4.0")
    "tsImplementation"("com.itsaky.androidide:tree-sitter-kotlin:3.4.0")

    "psiImplementation"("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.4.21")
}
