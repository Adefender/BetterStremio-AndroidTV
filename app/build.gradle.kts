plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.betterstremio.tv"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "io.betterstremio.tv"
        // nodejs-mobile needs API 21+, androidx.media3 needs 21+; 23 keeps WebView modern.
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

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
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        buildConfig = true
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
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    // FFmpeg audio decoders (DTS, TrueHD, AC3/E-AC3 when the TV has no hardware decoder).
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:$media3+1")
}
