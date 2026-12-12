plugins {
    id("com.android.application")
}

// arm64-v8a only by default (keeps the APK small). For an x86_64 emulator: -Pytclip.abis=arm64-v8a,x86_64
val abis: List<String> = (project.findProperty("ytclip.abis") as String?)
    ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

// Signing of the release build. Set YTCLIP_KEYSTORE_FILE and the matching passwords (see .github/workflows/ci.yml)
// to sign with your own key. Without them the APK is signed with the public development key in
// keystore/ytclip-dev.p12, so it can be installed: Android refuses an unsigned package.
val keystorePath = providers.environmentVariable("YTCLIP_KEYSTORE_FILE").orNull
val ownKeystore: String? = keystorePath?.takeIf { it.isNotBlank() && file(it).isFile }
if (!keystorePath.isNullOrBlank() && ownKeystore == null) {
    logger.warn("YTCLIP_KEYSTORE_FILE points to a file that does not exist; the development key is used instead.")
}
val devKeystore: File? = rootProject.file("keystore/ytclip-dev.p12").takeIf { it.isFile }
val releaseKeystore: File? = ownKeystore?.let { file(it) } ?: devKeystore
val buildingRelease = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
if (ownKeystore == null && devKeystore == null && buildingRelease) {
    logger.warn("No signing key found (keystore/ytclip-dev.p12 is missing): the release APK will be unsigned and cannot be installed.")
}

android {
    namespace = "com.khaledmmg.ytclip"
    compileSdk = 36 // Material 1.14.0 needs androidx.core 1.16.0, which requires compiling against API 36
    defaultConfig {
        applicationId = "com.khaledmmg.ytclip"
        minSdk = 29
        targetSdk = 35
        versionCode = 22
        versionName = "11.1"
        ndk { abiFilters += abis }
    }
    signingConfigs {
        create("release") {
            if (releaseKeystore != null) {
                storeFile = releaseKeystore
                // A JKS file starts with FE ED FE ED; anything else is read as PKCS #12.
                val magic = ByteArray(4)
                releaseKeystore.inputStream().use { it.read(magic, 0, 4) }
                storeType = if (magic.size == 4 && magic[0] == 0xFE.toByte() && magic[1] == 0xED.toByte() &&
                    magic[2] == 0xFE.toByte() && magic[3] == 0xED.toByte()
                ) "jks" else "pkcs12"
                if (ownKeystore != null) {
                    storePassword = providers.environmentVariable("YTCLIP_KEYSTORE_PASSWORD").orNull
                    keyAlias = providers.environmentVariable("YTCLIP_KEY_ALIAS").orNull
                    keyPassword = providers.environmentVariable("YTCLIP_KEY_PASSWORD").orNull
                    val missing = listOf("YTCLIP_KEYSTORE_PASSWORD", "YTCLIP_KEY_ALIAS", "YTCLIP_KEY_PASSWORD")
                        .filter { providers.environmentVariable(it).orNull.isNullOrBlank() }
                    if (missing.isNotEmpty()) {
                        throw GradleException("A signing key is configured but these are missing: ${missing.joinToString(", ")}")
                    }
                } else {
                    storePassword = "ytclip-dev"
                    keyAlias = "ytclip"
                    keyPassword = "ytclip-dev"
                    if (buildingRelease) {
                        logger.warn("The release APK is signed with the public development key (keystore/ytclip-dev.p12). " +
                            "Set YTCLIP_KEYSTORE_FILE and the matching passwords to sign with your own key.")
                    }
                }
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // signed with the configured key, or with the development key when none is configured
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { viewBinding = true }
    packaging { jniLibs { useLegacyPackaging = true } }  // needed so yt-dlp/python/ffmpeg can run
    // With built-in Kotlin only android.sourceSets may add Kotlin source directories. The sources live in
    // src/main/java and src/test/java, so those folders are registered as Kotlin directories explicitly.
    sourceSets {
        getByName("main") {
            kotlin.directories += "src/main/java"
            // The engine: its Kotlin sources, and the generated Java bridge to the Rust library. Only the
            // bridge package is taken; java/com/khaledmmg/ytclip/engine/ref/RefKt.java is the same class as
            // the Kotlin file class of the reference and would clash with it.
            kotlin.directories += "src/engine/kotlin"
            java.srcDir("../rust/ytclip-engine/java/rustanything")
        }
        getByName("test") { kotlin.directories += "src/test/java" }
    }
}

// The Rust engine for this machine, when it has been built (cargo build --manifest-path rust/ytclip-engine):
// the unit tests then run against it, and EngineParityTest compares its answers with the Kotlin reference.
val hostEngine = listOf("debug", "release")
    .flatMap { profile -> listOf("libytclip_engine.so", "libytclip_engine.dylib").map { rootProject.file("rust/ytclip-engine/target/$profile/$it") } }
    .firstOrNull { it.isFile }
tasks.withType<Test>().configureEach {
    if (hostEngine != null) systemProperty("rust-anything.lib.ytclip_engine", hostEngine.absolutePath)
    // The text helpers write the digits of the default locale; the tests expect the ones of a fixed locale.
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    val yt = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$yt")
    // ffmpeg stays on the 0.17.x line: the 0.18.x line publishes no ffmpeg artifact (the reference app uses 0.17.2 too)
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.17.4")
    implementation("io.github.junkfood02.youtubedl-android:aria2c:$yt")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    testImplementation("junit:junit:4.13.2")
    // The unit tests read JSON. android.jar only has stubs that throw "Stub!", so the reference implementation is used.
    testImplementation("org.json:json:20260814")
}
