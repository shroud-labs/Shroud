pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("shroudPlatform") {
            from(files("gradle/platform.versions.toml"))
        }
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "Shroud"

include(":app")
include(":core:designsystem")
include(":core:data")
include(":core:domain")
include(":engine:agent")
include(":engine:apk")
include(":engine:compiler")
include(":engine:git")
include(":engine:github")
include(":engine:libraries")
include(":engine:preview")
include(":engine:voice")
include(":engine:workspace")
include(":feature:projects")
include(":feature:publish")
include(":feature:settings")
include(":feature:studio")
