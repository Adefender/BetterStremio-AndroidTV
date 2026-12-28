plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    testOptions.unitTests.isReturnDefaultValues = true
    namespace = "io.betterstremio.tv"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "io.betterstremio.tv"
        // nodejs-mobile needs API 21+, androidx.media3 needs 21+; 23 keeps WebView modern.
        minSdk = 23
        targetSdk = 36
        // For a release, change only the name; the code follows from it (0.2.0 -> 200).
        versionName = (findProperty("appVersion") as String?) ?: "0.6.0"
        versionCode = versionName!!.split('.').map { it.toInt() }.let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        // Where the app looks for updates. -PupdateUrl and -PdevHooks=true are for testing.
        buildConfigField("String", "UPDATE_URL", "\"${findProperty("updateUrl") ?: "https://api.github.com/repos/Adefender/BetterStremio-AndroidTV/releases/latest"}\"")
        buildConfigField("boolean", "DEV_HOOKS", "${findProperty("devHooks") ?: false}")

        ndk {
            // armeabi-v7a matters: many TV boxes run a 32-bit userspace on 64-bit CPUs.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("libnode/bin")
            assets.srcDirs("src/main/assets-gen")
        }
    }

    buildTypes {
        release {
            // Compose runs far faster minified; the TV hardware needs it.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sideloaded build: signed with the local debug key so it installs over debug builds.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // nodejs-mobile's libnode.so must be extracted to disk to be dlopen'd reliably.
            useLegacyPackaging = true
        }
    }

    androidResources {
        // Keep web/server assets uncompressed-agnostic; nothing special needed, but never strip them.
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
    }
}

kotlin {
    jvmToolchain(17)
}

val media3 = "1.9.0"

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("androidx.core:core-ktx:1.17.0")

    // Stremio's own core (Rust, via JNI): account, library, addons, catalogs, streams, player state.
    implementation("com.github.Stremio.stremio-core-kotlin:stremio-core-kotlin-android:1.15.0")
    // The core's protobuf models; the core library lists it as a runtime dependency only.
    implementation("pro.streem.pbandk:pbandk-runtime:0.16.0")

    // Native TV UI
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.0.1")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // QR codes for the phone.
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    // FFmpeg audio decoders (DTS, TrueHD, AC3/E-AC3 when the TV has no hardware decoder).
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:$media3+1")
    // libass (MIT wrapper): full ASS/SSA subtitles, as in VLC and mpv.
    implementation("io.github.peerless2012:ass-media:0.5.1")
    implementation("io.github.peerless2012:ass-kt:0.5.1")
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.ui.ExperimentalComposeUiApi",
            "androidx.tv.material3.ExperimentalTvMaterial3Api",
            "androidx.media3.common.util.UnstableApi",
        )
    }
}
