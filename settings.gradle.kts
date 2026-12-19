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
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "Shroud"

include(":app")
include(":core:designsystem")
include(":core:data")
include(":core:domain")
include(":engine:agent")
include(":engine:compiler")
include(":engine:git")
include(":engine:github")
include(":engine:runtime")
include(":engine:voice")
include(":engine:workspace")
include(":feature:projects")
