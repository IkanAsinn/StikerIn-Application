plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
}

android {
    namespace = "com.ikanasinn.stikerin.core.webp"
    // Animated WebP is encoded with libwebp (git submodule core/webp/libwebp) through JNI.
    ndkVersion = libs.versions.ndk.get()
    defaultConfig {
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none")
                cFlags += listOf("-O2")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }
}

dependencies {
    testImplementation(libs.robolectric)
}
