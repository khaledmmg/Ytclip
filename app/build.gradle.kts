plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// arm64-v8a only by default (keeps the APK small). For an x86_64 emulator: -Pytclip.abis=arm64-v8a,x86_64
val abis: List<String> = (project.findProperty("ytclip.abis") as String?)
    ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

// Optional signing of the release build: set these environment variables (see .github/workflows/build.yml).
val releaseKeystore = providers.environmentVariable("YTCLIP_KEYSTORE_FILE").orNull

android {
    namespace = "com.khaledmmg.ytclip"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.khaledmmg.ytclip"
        minSdk = 29
        targetSdk = 35
        versionCode = 20
        versionName = "10.0"
        ndk { abiFilters += abis }
    }
    signingConfigs {
        create("release") {
            if (!releaseKeystore.isNullOrBlank()) {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("YTCLIP_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("YTCLIP_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("YTCLIP_KEY_PASSWORD").orNull
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // unsigned when no keystore is configured (assembleRelease then produces app-release-unsigned.apk)
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { viewBinding = true }
    packaging { jniLibs { useLegacyPackaging = true } }  // needed so yt-dlp/python/ffmpeg can run
}

dependencies {
    val yt = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$yt")
    // ffmpeg is 0.17.2: the 0.18.x line publishes no ffmpeg artifact (the reference app uses 0.17.2 too)
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.17.2")
    implementation("io.github.junkfood02.youtubedl-android:aria2c:$yt")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    testImplementation("junit:junit:4.13.2")
}
