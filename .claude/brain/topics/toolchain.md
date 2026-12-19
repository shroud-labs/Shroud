# Toolchain

Created by F1. Facts about the Shroud workspace build. Update when versions change.

## Versions (pinned in `gradle/libs.versions.toml`)

- Gradle 9.8.1 (wrapper), AGP 9.5.3, Kotlin 2.4.21, JDK 17 (Homebrew openjdk 17 on the dev Mac).
- compileSdk 37.1 (`release(37) { minorApiLevel = 1 }`; Compose 1.13 / material3 1.5 need it), targetSdk 36, minSdk 30 (C4; `SurfaceControlViewHost`).
- Compose 1.13.0, material3 1.5.0, activity 1.13.0, lifecycle 2.11.0 (includes `lifecycle-viewmodel-navigation3`), navigation3 1.2.0, Koin 4.2.2, coroutines 1.11.0, serialization 1.13.0, Kermit 2.2.0, DataStore 1.1.7, JGit 8.0.0.202612020050-r (+ slf4j-nop 2.0.17), desugar_jdk_libs 2.1.5 (app + engine:git, for JGit).

## Layout

- `build-logic` is an included build (`pluginManagement { includeBuild("build-logic") }`). It reads the root catalog via `versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }`.
- Plugin ids are also in the catalog (`libs.plugins.shroud.android.feature`), so modules use `alias(...)`.
- Conventions: `shroud.android.application`, `shroud.android.library`, `shroud.android.compose` (library + Compose, used by `core:designsystem`), `shroud.android.feature` (compose + `:core:designsystem` + lifecycle + Koin + coroutines), `shroud.kotlin.library` (pure JVM: `kotlin-jvm`, Java and JVM target from `jvmTarget`; used by `core:domain`).
- Convention helpers: `configureKotlinAndroid(CommonExtension)` and `configureCompose(CommonExtension)` in `build-logic/convention/src/main/kotlin/com/shroudlabs/shroud/buildlogic/`. Catalog lookups go through `libs.version("x")` / `libs.library("x")`.
- Root `build.gradle.kts` declares AGP, compose, jvm and serialization plugins with `apply false`, which puts them on the classpath the convention plugins apply them from (build-logic has them only as `compileOnly`).
- `gradle.properties`: configuration cache, build cache, and parallel are on. Typesafe project accessors are enabled (`projects.core.domain`).

## Gotchas

- AGP 9 has built-in Kotlin: don't apply `org.jetbrains.kotlin.android`. `CommonExtension` has no type parameters any more.
- `kotlin-dsl` in build-logic compiles Kotlin for JVM 25 by default under Gradle 9.8 while Java targets 17, which causes an "Inconsistent JVM Target" warning. Fixed with `kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }`.
- "Unable to strip libandroidx.graphics.path.so" during packaging is harmless (comes from Compose graphics).
- APK sizes with only the placeholder activity: ~13 MB debug, ~0.75 MB release (R8 + resource shrinking).
- The emulator crash buffer still has old S4 `com.shroud.spike.s4:preview` crashes. Filter by process when checking for Shroud crashes.
