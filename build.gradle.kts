// The Android Gradle plugin 9 has built-in Kotlin support, so the separate "org.jetbrains.kotlin.android"
// plugin is no longer applied (AGP 9 refuses it). AGP 9.5 would use its own default Kotlin version (2.2.10);
// this pins Kotlin 2.5.0 instead.
//
// The repositories are the ones of settings.gradle.kts, with Google's own first, so that the Android
// Gradle plugin and its marker are found there whichever classpath asks for them.
buildscript {
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        gradlePluginPortal()
        mavenCentral()
    }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0") }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}
