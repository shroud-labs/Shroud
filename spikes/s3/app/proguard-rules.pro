# JGit references JVM-only optional classes.
-dontwarn org.eclipse.jgit.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.management.**
-keep class org.eclipse.jgit.** { *; }
