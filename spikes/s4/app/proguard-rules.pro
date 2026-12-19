# The embedded compiler loads extensions/plugins by name from XML and META-INF/services.
-keep class org.jetbrains.kotlin.** { *; }
-keep class androidx.compose.compiler.plugins.** { *; }
-keep class com.android.tools.r8.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class java.lang.management.** { *; }
-keep class javax.management.** { *; }
-keep class javax.xml.stream.** { *; }
-keep class gnu.trove.** { *; }
# Compiled preview code links against Compose/AndroidX by name at runtime, so nothing there may be renamed or removed.
-keep class androidx.** { *; }
-dontwarn **
