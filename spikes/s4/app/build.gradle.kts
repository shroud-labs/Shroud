import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val kotlinVersion = "2.4.21"

android {
    namespace = "com.shroud.spike.s4"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.shroud.spike.s4"
        // SurfaceControlViewHost (embedding the preview process's UI) needs API 30.
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        aidl = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA", "META-INF/LICENSE*", "META-INF/NOTICE*")
            // The embedded compiler reads its own resources (extension XMLs, builtins) at runtime.
            pickFirsts += setOf("**/*")
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.material3:material3:1.5.0")

    // On-device toolchain (dev flavor only in the real app).
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:$kotlinVersion")
    implementation("org.jetbrains.kotlin:kotlin-compose-compiler-plugin-embeddable:$kotlinVersion")
    implementation("com.android.tools:r8:9.6.3")
    // javax.xml.stream is missing on Android; IntelliJ core reads its extension XMLs through it.
    implementation("javax.xml.stream:stax-api:1.0-2")
}

// ---- Assets for the on-device compiler: compile classpath jars + android.jar + plugin jar ----

val composePluginJar: Configuration = configurations.create("composePluginJar") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies { composePluginJar("org.jetbrains.kotlin:kotlin-compose-compiler-plugin-embeddable:$kotlinVersion") }

val previewGroups = listOf("androidx.", "org.jetbrains.kotlinx")
fun previewClasspath() = configurations.getByName("debugCompileClasspath").let { cfg ->
    cfg.incoming.artifactView {
        attributes { attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar") }
        componentFilter { id ->
            id is ModuleComponentIdentifier && (
                previewGroups.any { id.group.startsWith(it) } ||
                    (id.group == "org.jetbrains.kotlin" && id.module == "kotlin-stdlib")
                )
        }
    }.artifacts
}

abstract class CopyToolchainAssets : DefaultTask() {
    @get:InputFiles abstract val classpathJars: ConfigurableFileCollection
    @get:Input abstract val classpathNames: ListProperty<String>
    @get:InputFile abstract val androidJar: RegularFileProperty
    @get:InputFiles abstract val pluginJar: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val cp = File(out, "toolchain/cp").apply { mkdirs() }
        val names = classpathNames.get()
        classpathJars.files.forEachIndexed { i, f -> f.copyTo(File(cp, names[i]), overwrite = true) }
        androidJar.get().asFile.copyTo(File(out, "toolchain/android.jar"), overwrite = true)
        pluginJar.singleFile.copyTo(File(out, "toolchain/compose-plugin.jar"), overwrite = true)
    }
}

val copyToolchainAssets = tasks.register<CopyToolchainAssets>("copyToolchainAssets") {
    val arts = previewClasspath()
    classpathJars.from(arts.artifactFiles)
    classpathNames.set(provider {
        arts.artifacts.map { a ->
            val id = a.id.componentIdentifier as ModuleComponentIdentifier
            "${id.group}_${id.module}_${id.version}.jar"
        }
    })
    androidJar.set(androidComponents.sdkComponents.sdkDirectory.map { it.file("platforms/android-37.1/android.jar") })
    pluginJar.from(composePluginJar)
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyToolchainAssets, CopyToolchainAssets::outputDir)
    }
}
