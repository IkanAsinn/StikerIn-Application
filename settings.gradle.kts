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
        // Google's official Maven Central mirror first: repo.maven.apache.org answers CI with
        // HTTP 429 for large artifacts (e.g. Robolectric's native runtime). Central stays as fallback.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            name = "MavenCentralGoogleMirror"
        }
        mavenCentral()
    }
}

rootProject.name = "stikerin"

include(":app")
include(":core:model")
include(":core:database")
include(":core:data")
include(":core:designsystem")
include(":core:webp")
include(":core:segmentation")
include(":core:effects")
include(":core:fonts")
include(":core:media")
include(":core:whatsapp")
include(":core:testing")
include(":core:sync")
include(":feature:home")
include(":feature:pack")
include(":feature:picker")
include(":feature:settings")
include(":feature:editor")
