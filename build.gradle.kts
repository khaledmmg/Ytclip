// The Android Gradle plugin 9 has built-in Kotlin support, so the separate "org.jetbrains.kotlin.android"
// plugin is no longer applied (AGP 9 refuses it). AGP 9.5 would use its own default Kotlin version (2.2.10);
// this pins Kotlin 2.4.21 instead.
buildscript {
    repositories { mavenCentral(); gradlePluginPortal() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}
