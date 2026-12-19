pluginManagement {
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

rootProject.name = "knot"

include(":knot-contracts")
include(":knot-auth")
include(":knot-sync-db")
include(":knot-realtime")
include(":knot-media")
include(":knot-substrate-koog")
include(":knot-design-m3")
include(":knot-cli")
include(":examples:pulse-minimal")
