plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    id("com.google.devtools.ksp")
}

android {
    namespace = "app.hushpod.automute"
    compileSdk = 37
    ndkVersion = "27.2.12479018"

    defaultConfig {
        minSdk = 34
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    // 16 KB page alignment for whisper/llama .so files: Google Play requires
                    // it for apps targeting Android 15+ (updates without it are blocked from
                    // Feb 1, 2027).  NDK r28+ does this by default.
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    // Keep debug symbols in the library's .so files so :app's debugSymbolLevel = "FULL"
    // can extract and embed them into the Play AAB (while still stripping the shipped .so).
    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
            excludes += listOf("lib/x86/**", "lib/x86_64/**", "lib/armeabi-v7a/**")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}


ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)

    // Media3 for AudioProcessor, DefaultAudioProcessorChain, and ExoPlayer boundary observer
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.exoplayer)

    // Room for word-index blobs, mute/ad segments, rules, and checkpoints
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // sherpa-onnx v2.0.4 dynamic AAR (arm64-v8a only, 16 KB aligned); Tagger shares its libonnxruntime.so
    implementation(files("libs/sherpa-onnx-2.0.4-arm64.aar"))
    // Apache Commons Compress for extracting Parakeet 110M TDT .tar.bz2 archive on-device
    implementation("org.apache.commons:commons-compress:1.27.1")

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    testImplementation("androidx.room:room-testing:${libs.versions.room.get()}")
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
