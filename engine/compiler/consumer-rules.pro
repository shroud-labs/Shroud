# kotlinc loads extensions and plugins by name (extension XMLs, META-INF/services); D8 likewise.
-keep class org.jetbrains.kotlin.** { *; }
-keep class androidx.compose.compiler.plugins.** { *; }
-keep class com.android.tools.r8.** { *; }
# JDK APIs missing on ART, stubbed or added for the compiler (S4 gotcha 3).
-keep class java.lang.management.** { *; }
-keep class javax.management.** { *; }
-keep class javax.xml.stream.** { *; }
-keep class gnu.trove.** { *; }
# Code compiled on the phone links against Shroud's copies of these by name, so nothing may be renamed or removed.
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class androidx.** { *; }
-keep class org.koin.** { *; }
-dontwarn **
