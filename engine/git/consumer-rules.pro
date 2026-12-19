# JGit references JVM-only optional classes and loads its texts as resource bundles by class name.
-dontwarn org.eclipse.jgit.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.management.**
-keep class org.eclipse.jgit.** { *; }
