// See gen/android/ANDROID_SETUP.md — hand-authored, reconcile against a real
// `pnpm tauri android init` run before building. In particular, the
// `org.mozilla.rust-android-gradle.rust-android` plugin version and the Rust
// build-task wiring it needs (linking this module to the `harbor` crate in
// ../../../) should be diffed against whatever a fresh `tauri android init`
// produces for your installed `@tauri-apps/cli` version.
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.mozilla.rust-android-gradle.rust-android") version "0.9.6"
}

val tauriProperties = Properties().apply {
    val propFile = file("tauri.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "app.harbor"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.harbor"
        minSdk = 24
        targetSdk = 34
        versionCode = tauriProperties.getProperty("tauri.android.versionCode", "1").toInt()
        versionName = tauriProperties.getProperty("tauri.android.versionName", "0.9.21")
        manifestPlaceholders["usesCleartextTraffic"] = "false"
    }

    buildTypes {
        getByName("debug") {
            isDebuggable = true
            isJniDebuggable = true
            isMinifyEnabled = false
        }
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs.useLegacyPackaging = false
    }
}

rust {
    rootDirRel = "../../../"
}

// Media3 version shared by every media3-* artifact below — bump them
// together, they're not independently versioned.
val media3Version = "1.5.1"

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.leanback:leanback:1.0.0")

    // ExoPlayer/Media3 native Android playback backend (ExoPlayerController.kt
    // / HarborPlayerPlugin.kt) — hardware decode, HDR10/Dolby Vision, and
    // Atmos/DTS/TrueHD passthrough on Shield Pro-class hardware.
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

afterEvaluate {
    // Wires the Rust `harbor` crate (src-tauri) into this module's ABI
    // splits so `assembleDebug`/`assembleRelease` cross-compile and package
    // the cdylib for each target ABI. `tauri android init` normally
    // generates this task graph automatically; kept minimal here since it's
    // the one piece of the real template I have the least confidence
    // reproducing exactly without being able to run it.
    tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }
        .configureEach { dependsOn("cargoBuild") }
}
