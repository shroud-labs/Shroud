# kotlinc loads extensions and plugins by name (extension XMLs, META-INF/services); D8 likewise.
-keep class org.jetbrains.kotlin.** { *; }
-keep class androidx.compose.compiler.plugins.** { *; }
-keep class org.jetbrains.kotlinx.serialization.compiler.** { *; }
-keep class com.android.tools.r8.** { *; }
# JDK APIs missing on ART, stubbed or added for the compiler (S4 gotcha 3).
-keep class java.lang.management.** { *; }
-keep class javax.management.** { *; }
-keep class javax.xml.stream.** { *; }
-keep class gnu.trove.** { *; }
# Code compiled on the phone links against Shroud's copies of the platform (gradle/platform.versions.toml)
# by name, so nothing may be renamed or removed. The build fails when a platform class isn't covered here
# (CopyCompilerToolchain reads the `-keep class <package>.**` lines of this file).
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class androidx.** { *; }
-keep class org.koin.** { *; }
-keep class io.ktor.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class _COROUTINE.** { *; }
-keep class android.support.v4.** { *; }
-keep class co.touchlab.stately.** { *; }
-keep class com.charleskorn.kaml.** { *; }
-keep class com.google.common.util.concurrent.** { *; }
-keep class it.krzeminski.snakeyaml.** { *; }
-keep class net.thauvin.erik.urlencoder.** { *; }
-keep class org.intellij.lang.annotations.** { *; }
-keep class org.jetbrains.annotations.** { *; }
-keep class org.jspecify.annotations.** { *; }
-keep class org.slf4j.** { *; }
-dontwarn **
