pluginManagement {
    repositories {
        google()
        // Maven Central through Google's CDN mirror, which keeps every
        // file when the main host drops some.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Maven Central through Google's CDN mirror, which keeps every
        // file when the main host drops some.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
    }
}
rootProject.name = "Chek"
include(":app")
