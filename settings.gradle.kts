// Maven Central answers "429 Too Many Requests" to some addresses shared by CI runners, and Gradle stops
// at the first repository that fails instead of trying the next one. Google's mirror of Central is
// therefore tried before Central itself, which stays as the fallback. Google's own repository comes first:
// it has the Android Gradle plugin, which the mirror does not carry.
pluginManagement {
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
}
rootProject.name = "YtClip"
include(":app")
